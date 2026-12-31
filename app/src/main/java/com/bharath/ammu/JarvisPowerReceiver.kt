package com.bharath.ammu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Local charging & low-battery spoken alerts.
 */
class JarvisPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val msg = when (intent?.action) {
            Intent.ACTION_POWER_CONNECTED -> "Charger connected."
            Intent.ACTION_POWER_DISCONNECTED -> "Charger disconnected."
            Intent.ACTION_BATTERY_LOW -> "Battery is low. Please plug in the charger."
            else -> return
        }
        QuickControlService.instance?.speakIfEnabled(msg)
    }
}
