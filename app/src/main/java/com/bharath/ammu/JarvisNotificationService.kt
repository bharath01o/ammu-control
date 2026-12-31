package com.bharath.ammu

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

data class BufferedNotification(
    val appName: String,
    val title: String,
    val text: String,
    val timestampMs: Long
)

/**
 * Local zero-token notification reader (opt-in via Android Notification Access settings).
 * Keeps only the latest 12 notifications in memory—never uploaded or saved to cloud.
 */
class JarvisNotificationService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse { pkg.substringAfterLast('.') }

        recent.add(
            0,
            BufferedNotification(
                appName = appLabel,
                title = title,
                text = text,
                timestampMs = System.currentTimeMillis()
            )
        )
        while (recent.size > 12) {
            recent.removeAt(recent.size - 1)
        }
    }

    companion object {
        private val recent = CopyOnWriteArrayList<BufferedNotification>()

        fun buildSummary(limit: Int = 5): String {
            if (recent.isEmpty()) {
                return "No new notifications right now. Make sure Notification Access is turned on for Jarvis."
            }
            val items = recent.take(limit).joinToString(". ") { n ->
                val body = listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(": ")
                "${n.appName}: ${body.take(80)}"
            }
            return "Latest notifications: $items."
        }

        fun clear(): String {
            recent.clear()
            return "Cleared buffered notifications."
        }
    }
}
