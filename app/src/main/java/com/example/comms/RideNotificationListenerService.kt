package com.example.comms

import android.app.Notification
import android.app.RemoteInput
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.RideModeApp

data class CapturedMessage(
    val packageName: String,
    val sourceLabel: String,
    val sender: String,
    val text: String,
    val replyAction: Notification.Action?,
    val remoteInput: RemoteInput?
)

class RideNotificationListenerService : NotificationListenerService() {

    private val recentKeys = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val isWhatsApp = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"
        val isSmsApp = pkg.contains("messaging") ||
            pkg.contains("mms") ||
            pkg.contains("sms") ||
            notification.category == Notification.CATEGORY_MESSAGE

        if (!isWhatsApp && !isSmsApp) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isBlank() || text.isBlank()) return

        // Deduplicate rapid notification updates for the same message
        val dedupeKey = "$pkg|$sender|$text"
        val now = System.currentTimeMillis()
        synchronized(recentKeys) {
            val prev = recentKeys[dedupeKey]
            if (prev != null && now - prev < 8_000L) return
            recentKeys[dedupeKey] = now
            if (recentKeys.size > 40) {
                val oldest = recentKeys.keys.firstOrNull()
                if (oldest != null) recentKeys.remove(oldest)
            }
        }

        val replyAction = notification.actions?.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true
        }
        val remoteInput = replyAction?.remoteInputs?.firstOrNull()

        val sourceLabel = if (isWhatsApp) "WhatsApp" else "SMS"
        val captured = CapturedMessage(
            packageName = pkg,
            sourceLabel = sourceLabel,
            sender = sender,
            text = text,
            replyAction = replyAction,
            remoteInput = remoteInput
        )
        (application as? RideModeApp)?.commsCoordinator?.onIncomingMessage(captured)
    }
}
