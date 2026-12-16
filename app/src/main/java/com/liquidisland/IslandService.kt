package com.liquidisland

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.BatteryManager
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
        const val ACTION_DEMO_SONG = "com.liquidisland.DEMO_SONG"
        const val EXTRA_SONG = "song"
        const val ACTION_PLAY_PAUSE = "com.liquidisland.PLAY_PAUSE"
        const val ACTION_NEXT = "com.liquidisland.NEXT"
        const val ACTION_PREV = "com.liquidisland.PREV"
        private const val CHANNEL = "island"
        private const val CHANNEL_MEDIA = "island_media"
        private const val NOTIF_ID = 1
        private const val NOTIF_MEDIA_ID = 2

        @Volatile
        var running = false

        /** When > 0 a freshly added view peeks (expands briefly) to announce itself. */
        @Volatile
        var peekOnNext: Int = 0

        @Volatile
        var lastError: String = ""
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
    private var lastBattery = -1
    private var lastCharging = false
    private var screenOn = true
    private var lastAddedAt = 0L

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
            val changed = cleaned.size != timers.size ||
                cleaned.any { t -> timers.none { it.key == t.key && it.baseMs == t.baseMs } }
            if (changed) {
                timers = cleaned
                pushToView()
            }
            handler.postDelayed(this, 1000)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            updateBattery(intent)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            screenOn = intent?.action == Intent.ACTION_SCREEN_ON
            view?.onScreen(screenOn)
            if (screenOn) syncOverlay()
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
            pushToView()
            view?.peek(prefs.i("peekSecs"))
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
        // battery + screen state
        updateBattery(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        try {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
        } catch (e: Exception) {
        }
    }

    private fun updateBattery(intent: Intent?) {
        if (intent == null) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val lvl = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING ||
            intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_FULL
        if (lvl != lastBattery || charging != lastCharging) {
            lastBattery = lvl
            lastCharging = charging
            val v = view
            if (v != null) {
                v.batteryLevel = lvl
                v.charging = charging
                v.invalidate()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null && !prefs.b("enabled")) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> tracker.playPause()
            ACTION_NEXT -> tracker.next()
            ACTION_PREV -> tracker.prev()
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
            ACTION_DEMO_SONG -> {
                val n = intent.getIntExtra(EXTRA_SONG, 1)
                tracker.demoSong(n, 60000)
                handler.removeCallbacks(stopAfterDemo)
                if (!prefs.b("enabled")) handler.postDelayed(stopAfterDemo, 61000)
            }
        }
        if (current == null && timers.isEmpty() && notices.isEmpty()) {
            // make sure something is visible straight away
            handler.postDelayed({ if (view == null) syncOverlay() }, 300)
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
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
        }
        tracker.stop()
        try {
            getSystemService(NotificationManager::class.java).cancel(NOTIF_MEDIA_ID)
        } catch (e: Exception) {
        }
        removeOverlay()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "M Island", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
        )
        // Media card in the shade with real play / pause / next / previous buttons.
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MEDIA, "M Island media controls", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    private fun pi(req: Int, intent: Intent): android.app.PendingIntent =
        android.app.PendingIntent.getService(
            this, req, intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildNotification(): Notification {
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("M Island is running")
            .setContentText("Tap to open settings")
            .setContentIntent(open)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .build()
    }

    /** The media card: current song + transport buttons, straight in the shade. */
    private fun buildMediaNotification(t: Track): Notification {
        val open = android.app.PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(this, CHANNEL_MEDIA)
            .setContentTitle(t.title.ifEmpty { "Now playing" })
            .setContentText(listOf(t.artist, t.album).filter { it.isNotEmpty() }.joinToString(" — ").ifEmpty { "M Island" })
            .setSmallIcon(R.drawable.ic_stat)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "Previous", pi(10, Intent(this, IslandService::class.java).setAction(ACTION_PREV))).build())
            .addAction(Notification.Action.Builder(null, if (t.playing) "Pause" else "Play", pi(11, Intent(this, IslandService::class.java).setAction(ACTION_PLAY_PAUSE))).build())
            .addAction(Notification.Action.Builder(null, "Next", pi(12, Intent(this, IslandService::class.java).setAction(ACTION_NEXT))).build())
        if (t.art != null) b.setLargeIcon(t.art)
        return b.build()
    }

    private var mediaNotifKey = ""

    private fun updateMediaNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        val t = current
        if (t == null || !prefs.b("mediaNotif")) {
            if (mediaNotifKey.isNotEmpty()) {
                nm.cancel(NOTIF_MEDIA_ID)
                mediaNotifKey = ""
            }
            return
        }
        val key = t.key() + "|" + t.playing
        if (key == mediaNotifKey) return
        mediaNotifKey = key
        try {
            nm.notify(NOTIF_MEDIA_ID, buildMediaNotification(t))
        } catch (e: Exception) {
        }
    }

    private fun pushToView() {
        val v = view
        if (v != null) {
            v.update(current, timers, notices)
        }
        updateMediaNotification()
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
                    if (key == "notifs" && Notifier.listener != null) lastNoticeKey = ""
                }
                pushToView()
            }
            "mediaNotif" -> {
                mediaNotifKey = ""
                updateMediaNotification()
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

    /** True during the quiet-hours window (e.g. 23:00 → 07:00, wraps around midnight). */
    private fun inQuietHours(): Boolean {
        if (!prefs.b("quietOn")) return false
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val from = prefs.i("quietFrom").coerceIn(0, 23)
        val to = prefs.i("quietTo").coerceIn(0, 23)
        return if (from <= to) h in from until to else (h >= from || h < to)
    }

    private fun syncOverlay() {
        val idle = current == null && timers.isEmpty() && notices.isEmpty()
        val want = Settings.canDrawOverlays(this) && !(prefs.b("hideIdle") && idle) && !inQuietHours()
        if (want && view == null) addOverlay() else if (!want && view != null) removeOverlay()
    }

    private fun place(p: WindowManager.LayoutParams, v: IslandView) {
        val x = (prefs.i("x") * v.unit).toInt()
        val y = (prefs.i("y") * v.unit - v.pad).toInt()
        // keep inside the screen horizontally so it can never be lost off-screen
        val dm = resources.displayMetrics
        val halfW = (prefs.i("w") * v.unit) / 2f
        val minX = (-(dm.widthPixels / 2f - halfW - 4 * v.unit)).toInt()
        val maxX = (dm.widthPixels / 2f - halfW - 4 * v.unit).toInt()
        val clampedX = x.coerceIn(minX, maxX)
        val clampedY = y.coerceIn((-v.pad).toInt(), (dm.heightPixels * 0.86f).toInt())
        p.x = clampedX
        p.y = clampedY
    }

    private fun addOverlay() {
        val v = IslandView(this, prefs)
        v.listener = object : IslandView.Listener {
            override fun onPlayPause() = runOnUi { tracker.playPause() }
            override fun onNext() = runOnUi { tracker.next() }
            override fun onPrev() = runOnUi { tracker.prev() }
            override fun onSeek(fraction: Float) = runOnUi { tracker.seek(fraction) }
            override fun onOpenApp() = runOnUi { tracker.openApp() }
            override fun onOpenPkg(pkg: String) = runOnUi { openPackage(pkg) }
            override fun onUserMoved(xDp: Int, yDp: Int) {
                prefs.setI("x", xDp)
                prefs.setI("y", yDp)
            }
            override fun onFavorite(key: String, fav: Boolean) {
                val cur = prefs.s("favorites").split('\n').toMutableSet()
                if (fav) cur.add(key) else cur.remove(key)
                prefs.setS("favorites", cur.joinToString("\n"))
            }
        }
        v.favoriteProvider = { key -> prefs.s("favorites").split('\n').contains(key) }
        v.positionProvider = { tracker.position() }
        v.batteryLevel = lastBattery
        v.charging = lastCharging
        v.onScreen(screenOn)
        // camera cutout position so the expanded card never hides behind it
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val dm = resources.displayMetrics
                val ci = wm.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.displayCutout())
                if (ci.top > 0 || ci.left > 0 || ci.right > 0) {
                    v.cameraLeft = ci.left
                    v.cameraRight = dm.widthPixels - ci.right
                    v.cameraBottom = ci.top
                }
            }
        } catch (e: Exception) {
        }
        // CRITICAL: sizes must be computed before the view is added (v2 bug)
        v.reload()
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
        p.title = "MIsland"
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        place(p, v)
        try {
            wm.addView(v, p)
            view = v
            lp = p
            lastAddedAt = System.currentTimeMillis()
            lastError = ""
            if (peekOnNext > 0) {
                val s = peekOnNext
                peekOnNext = 0
                v.peek(s)
            }
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
        }
    }

    private fun runOnUi(block: () -> Unit) {
        try {
            block()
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
