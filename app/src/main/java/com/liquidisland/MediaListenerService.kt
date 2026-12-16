package com.liquidisland

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Notification access gives the app two things: reading active media sessions
 * and turning status bar notifications into island cards (stopwatch, timer,
 * messages).
 */
class MediaListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) Notifier.onPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) Notifier.onRemoved(sbn)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val active = activeNotifications
            if (active != null) {
                for (sbn in active) Notifier.onPosted(sbn)
            }
        } catch (e: Exception) {
        }
    }
}
