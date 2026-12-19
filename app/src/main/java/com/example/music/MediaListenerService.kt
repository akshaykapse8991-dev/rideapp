package com.example.music

import android.service.notification.NotificationListenerService

/**
 * Empty NotificationListenerService declaration required by Android's MediaSessionManager
 * so RideMode can read and control active media sessions (Spotify, YouTube Music, etc.)
 * without hijacking Bluetooth headset hardware button broadcasts.
 */
class MediaListenerService : NotificationListenerService()
