package com.liquidisland

import android.service.notification.NotificationListenerService

/**
 * Empty on purpose. Having notification-listener access is what lets the app
 * read active media sessions (Spotify, Lark Player, ...).
 */
class MediaListenerService : NotificationListenerService()
