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
        const val ACTION_DEMO_LONG = "com.liquidisland.DEMO_LONG"
        private const val CHANNEL = "island"

        @Volatile
        var running = false

        /** When true a freshly updated view peeks (expands briefly) to announce content. */
        @Volatile
        var peekOnNext: Int = 0
    }

    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private lateinit var tracker: MediaTracker
    private val handler = Handler(Looper.getMainLooper())
    private var view: IslandView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var current: Track? = null
    private var timers: List<TimerCard> = emptyList()
    private var notices: List<Notice> = emptyList()
    private var lastNoticeKey: String = ""
    private var timerTick: Runnable? = null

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

    private val timerScanner = object : Runnable {
        override fun run() {
            val now = Notifier.snapshotTimers()
            val cleaned = now.filter { !it.finished() }
            val changed = cleaned.size != timers.size || cleaned.firstOrNull()?.key != timers.firstOrNull()?.key ||
                cleaned.any { t -> timers.none { it.key == t.key } }
            if (changed) {
                timers = cleaned
                pushToView()
            }
            handler.postDelayed(this, 1000)
        }
    }

    private val notifListener: () -> Unit = {
        val n = Notifier.snapshotNotices()
        val t = Notifier.snapshotTimers().filter { !it.finished() }
        val oldCount = notices.size
        notices = n
        timers = t
        val newest = n.lastOrNull()
        if (newest != null && newest.key != lastNoticeKey) {
            lastNoticeKey = newest.key
            if (oldCount <= notices.size && prefs.b("notifs")) {
                pushToView()
                view?.peek(prefs.i("peekSecs"))
            } else {
                pushToView()
            }
        } else {
            pushToView()
        }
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
        Notifier.attach(this, prefs)
        Notifier.peekListener = { _ ->
            pushToView()
            view?.peek(prefs.i("peekSecs"))
        }
        Notifier.listener = notifListener
        tracker = MediaTracker(this, prefs) { t, reason -> onTrack(t, reason) }
        tracker.start()
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        handler.post(poll)
        handler.post(timerScanner)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null && !prefs.b("enabled")) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_DEMO -> {
                tracker.demo(15000)
                handler.removeCallbacks(stopAfterDemo)
                if (!prefs.b("enabled")) handler.postDelayed(stopAfterDemo, 16000)
            }
            ACTION_DEMO_LONG -> {
                tracker.demo(60000)
                handler.removeCallbacks(stopAfterDemo)
                if (!prefs.b("enabled")) handler.postDelayed(stopAfterDemo, 61000)
            }
        }
        syncOverlay()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(poll)
        handler.removeCallbacks(stopAfterDemo)
        handler.removeCallbacks(timerScanner)
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        if (Notifier.listener === notifListener) Notifier.listener = null
        Notifier.peekListener = null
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

    private fun pushToView() {
        val v = view
        if (v != null) {
            v.update(current, timers, notices)
        }
        syncOverlay()
    }

    private fun onTrack(t: Track?, reason: String) {
        current = t
        pushToView()
        if (t != null && t.playing && reason == "track" && prefs.b("peek")) {
            view?.peek(prefs.i("peekSecs"))
        }
    }

    private fun onPref(key: String?) {
        when (key) {
            "anyPlayer", "notifs", "timers", "notifOngoing" -> {
                if (key == "anyPlayer") tracker.refreshNow()
                if (key == "notifs" || key == "timers") {
                    notices = Notifier.snapshotNotices()
                    timers = Notifier.snapshotTimers().filter { !it.finished() }
                }
                pushToView()
            }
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
        val idle = current == null && timers.isEmpty() && notices.isEmpty()
        val want = Settings.canDrawOverlays(this) && !(prefs.b("hideIdle") && idle)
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
            override fun onOpenPkg(pkg: String) = openPackage(pkg)
            override fun onExpandWide() {}
            override fun onUserMoved(xDp: Int, yDp: Int) {
                prefs.setI("x", xDp)
                prefs.setI("y", yDp)
            }
        }
        v.positionProvider = { tracker.position() }
        v.setTrack(current)
        v.update(current, timers, notices)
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
            if (peekOnNext > 0) {
                val s = peekOnNext
                peekOnNext = 0
                v.peek(s)
            }
        } catch (e: Exception) {
        }
    }

    private fun openPackage(pkg: String) {
        try {
            val i = packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            }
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
