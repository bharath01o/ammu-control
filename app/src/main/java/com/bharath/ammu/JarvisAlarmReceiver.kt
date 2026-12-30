package com.bharath.ammu

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * Fires timed reminders, alarms, and focus timers even when Jarvis is closed.
 */
class JarvisAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val label = intent?.getStringExtra(EXTRA_LABEL)?.trim().orEmpty().ifEmpty { "Jarvis Reminder" }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Jarvis Timers & Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts for voice timers, alarms, and timed reminders"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            context,
            label.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Jarvis Alert")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        nm.notify((System.currentTimeMillis() and 0x7FFFFFFF).toInt(), notif)
        QuickControlService.instance?.speakIfEnabled("Alert: $label")
    }

    companion object {
        const val CHANNEL_ID = "jarvis_alarms_channel"
        const val EXTRA_LABEL = "extra_alarm_label"
    }
}
