package com.beru.driveline

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Presence of this service lets the user grant Driveline notification access,
 * which Android requires before an app may read active media sessions
 * (now-playing title/artist/artwork and transport controls). Driveline does
 * not read or store notification contents.
 */
class MediaAccessService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) { /* unused */ }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { /* unused */ }
}
