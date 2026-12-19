package app.fp6launcher

import android.service.notification.NotificationListenerService

/**
 * Exists only so the user can grant "notification access", which Android requires before an app may
 * see other apps' music sessions. It does not read, store or react to any notification.
 */
class MediaListener : NotificationListenerService()
