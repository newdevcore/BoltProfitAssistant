package ro.boltprofit.assistant.privacy

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Notification access is not abused to silently suppress system notifications. */
class PrivacyNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) { /* no payload persisted */ }
}
