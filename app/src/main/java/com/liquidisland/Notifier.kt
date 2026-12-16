package com.liquidisland

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import java.util.LinkedHashMap

/**
 * Collects status bar notifications through [MediaListenerService] and turns
 * them into island cards: running stopwatch / countdown timers and normal
 * notifications. Everything runs on the main thread.
 */
object Notifier {
    private val handler = Handler(Looper.getMainLooper())
    private val notices = LinkedHashMap<String, Notice>()
    private val timers = LinkedHashMap<String, TimerCard>()
    private val removedAt = HashMap<String, Long>()

    @Volatile
    var listener: (() -> Unit)? = null

    private var ctxRef: Context? = null
    private var prefsRef: Prefs? = null

    fun attach(ctx: Context, prefs: Prefs) {
        ctxRef = ctx.applicationContext
        prefsRef = prefs
    }

    fun snapshotNotices(): List<Notice> = notices.values.toList()
    fun snapshotTimers(): List<TimerCard> = timers.values.toList()

    private fun changed() {
        listener?.invoke()
    }

    private fun key(sbn: StatusBarNotification): String = sbn.packageName + "|" + sbn.id + "|" + sbn.tag

    fun onPosted(sbn: StatusBarNotification) {
        val ctx = ctxRef ?: return
        val prefs = prefsRef ?: return
        if (!prefs.b("notifs") && !prefs.b("timers")) return
        if (sbn.packageName == ctx.packageName) return
        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val k = key(sbn)

        val showChrono = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) ||
            extras.containsKey(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) ||
            n.category == Notification.CATEGORY_STOPWATCH
        if (showChrono && prefs.b("timers")) {
            // SystemUI uses the notification's `when` as the chronometer base.
            val base = if (n.`when` > 0L) n.`when` else System.currentTimeMillis()
            val countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false) ||
                n.category == Notification.CATEGORY_ALARM
            val title = (extras.getCharSequence(Notification.EXTRA_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString()
            val label = AppMatcher.appLabel(ctx, sbn.packageName)
            val pal = if (countDown) Palette.TIMER_DOWN else Palette.STOPWATCH
            timers[k] = TimerCard(k, sbn.packageName, label, title, base, countDown, base, pal)
            removedAt.remove(k)
            changed()
            return
        }

        if (!prefs.b("notifs")) return
        val isMedia = n.extras.containsKey("android.mediaSession") ||
            n.category == Notification.CATEGORY_TRANSPORT ||
            n.category == Notification.CATEGORY_CALL ||
            n.category == Notification.CATEGORY_SERVICE
        if (isMedia) return
        if (sbn.isOngoing && !prefs.b("notifOngoing")) return

        val group = sbn.groupKey
        if (group != null && n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val title = (extras.getCharSequence(Notification.EXTRA_TITLE) ?: "").toString().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            ?: "").toString().trim()
        if (title.isEmpty() && text.isEmpty()) return

        val label = AppMatcher.appLabel(ctx, sbn.packageName)
        val pal = Palette.NOTE
        notices[k] = Notice(k, sbn.packageName, label, title.ifEmpty { label }, text, sbn.postTime, pal)
        while (notices.size > 8) {
            val first = notices.keys.first()
            notices.remove(first)
        }
        removedAt.remove(k)
        changed()
    }

    fun onRemoved(sbn: StatusBarNotification) {
        val k = key(sbn)
        var any = false
        if (notices.remove(k) != null) any = true
        if (timers.remove(k) != null) any = true
        if (any) changed()
    }

    /** Lets the island show each new notification briefly. */
    fun onPeek(notice: Notice) {
        val prefs = prefsRef ?: return
        if (!prefs.b("notifs")) return
        val handler2 = handler
        handler2.post { peekListener?.invoke(notice.key) }
    }

    @Volatile
    var peekListener: ((String) -> Unit)? = null

    fun clear() {
        notices.clear()
        timers.clear()
        removedAt.clear()
    }
}
