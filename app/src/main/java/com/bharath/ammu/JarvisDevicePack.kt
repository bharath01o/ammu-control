package com.bharath.ammu

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Local zero-token, zero-API-key Jarvis v4.5 Power Pack:
 * - Device controls (flashlight, volume, battery, time, date)
 * - Timed reminders, countdown timers & alarms (AlarmManager + AlarmClock)
 * - Voice calculator & unit converter
 * - Habit & workout streak tracker
 * - Routine modes (work, night, driving)
 * - Clipboard reader
 * - Bill vault
 * - Offline Indian-language phrasebook
 * - WhatsApp / SMS quick-send drafts
 */
class JarvisDevicePack(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    // --- Flashlight ---
    fun setFlashlight(on: Boolean): String {
        return runCatching {
            val cm = context.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "No flashlight found on this phone."
            cm.setTorchMode(id, on)
            if (on) "Flashlight on." else "Flashlight off."
        }.getOrElse { "Could not toggle flashlight." }
    }

    // --- Volume ---
    fun adjustVolume(action: String): String {
        val am = context.getSystemService(AudioManager::class.java)
        return when (action) {
            "up" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Volume up."
            }
            "down" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Volume down."
            }
            "mute" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Muted."
            }
            "max" -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                "Volume set to maximum."
            }
            else -> "Volume unchanged."
        }
    }

    // --- Battery / Time / Date ---
    fun batteryStatus(): String {
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return if (pct >= 0) {
            "Battery is at $pct percent" + if (charging) " and charging." else "."
        } else {
            "Could not read battery level."
        }
    }

    fun currentTime(): String =
        "It is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) + "."

    fun currentDate(): String =
        "Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date()) + "."

    // --- Timed Reminders & Countdown Timers ---
    fun scheduleTimerMinutes(minutes: Int, label: String): String {
        val mins = minutes.coerceIn(1, 720)
        val cleanLabel = label.trim().ifEmpty { "$mins minute timer" }
        val triggerAt = System.currentTimeMillis() + mins * 60_000L

        val alarmMgr = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            (triggerAt and 0x7FFFFFFF).toInt(),
            Intent(context, JarvisAlarmReceiver::class.java).putExtra(JarvisAlarmReceiver.EXTRA_LABEL, cleanLabel),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmMgr?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmMgr?.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
        prefs.edit()
            .putLong(KEY_ACTIVE_TIMER_END, triggerAt)
            .putString(KEY_ACTIVE_TIMER_LABEL, cleanLabel)
            .apply()
        return "Timer set for $mins minute${if (mins == 1) "" else "s"}: $cleanLabel."
    }

    fun timeLeftOnTimer(): String {
        val end = prefs.getLong(KEY_ACTIVE_TIMER_END, 0L)
        val label = prefs.getString(KEY_ACTIVE_TIMER_LABEL, "timer").orEmpty()
        val diffMs = end - System.currentTimeMillis()
        if (end <= 0L || diffMs <= 0L) return "No active timer running."
        val totalSec = (diffMs / 1000L).toInt()
        val mins = totalSec / 60
        val secs = totalSec % 60
        return if (mins > 0) "$mins minutes and $secs seconds left on $label."
        else "$secs seconds left on $label."
    }

    fun setSystemAlarm(hour: Int, minute: Int, label: String): String {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val msg = label.trim().ifEmpty { "Jarvis Alarm" }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, msg)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        if (!ok) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h)
                set(Calendar.MINUTE, m)
                set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            val minsAway = ((cal.timeInMillis - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
            return scheduleTimerMinutes(minsAway, msg)
        }
        val amPm = if (h >= 12) "PM" else "AM"
        val dispH = if (h % 12 == 0) 12 else h % 12
        return "Alarm set for $dispH:${String.format(Locale.US, "%02d", m)} $amPm."
    }

    // --- Voice Calculator & Unit Converter ---
    fun calculateOrConvert(raw: String): String {
        val text = raw.lowercase(Locale.getDefault()).trim()

        // Percentage: "15 percent of 2400"
        Regex("""(\d+(?:\.\d+)?)\s*(?:percent|%)\s+of\s+(\d+(?:\.\d+)?)""").find(text)?.let { m ->
            val p = m.groupValues[1].toDouble()
            val v = m.groupValues[2].toDouble()
            val ans = (p / 100.0) * v
            return "$p percent of $v is ${formatNum(ans)}."
        }

        // Unit conversions
        Regex("""(\d+(?:\.\d+)?)\s*(km|kilometer|kilometers|mile|miles|kg|kilogram|gram|grams|c|celsius|f|fahrenheit)\s+(?:to|in)\s+(km|kilometer|kilometers|mile|miles|kg|kilogram|gram|grams|c|celsius|f|fahrenheit)""")
            .find(text)?.let { m ->
                val v = m.groupValues[1].toDouble()
                val from = m.groupValues[2]
                val to = m.groupValues[3]
                val res: Double? = when {
                    from.startsWith("km") || from.startsWith("kilo") && to.startsWith("mile") -> v * 0.621371
                    from.startsWith("mile") && (to.startsWith("km") || to.startsWith("kilo")) -> v * 1.60934
                    from.startsWith("kg") && to.startsWith("g") -> v * 1000.0
                    from.startsWith("g") && to.startsWith("kg") -> v / 1000.0
                    from.startsWith("c") && to.startsWith("f") -> (v * 9.0 / 5.0) + 32.0
                    from.startsWith("f") && to.startsWith("c") -> (v - 32.0) * 5.0 / 9.0
                    else -> null
                }
                if (res != null) return "${formatNum(v)} $from is ${formatNum(res)} $to."
            }

        // Basic math: a + b, a - b, a * b, a / b
        val cleaned = text
            .replace("plus", "+")
            .replace("minus", "-")
            .replace("times", "*")
            .replace("multiplied by", "*")
            .replace("into", "*")
            .replace("x", "*")
            .replace("divided by", "/")
            .replace("by", "/")
        Regex("""(-?\d+(?:\.\d+)?)\s*([+\-*/])\s*(-?\d+(?:\.\d+)?)""").find(cleaned)?.let { m ->
            val a = m.groupValues[1].toDouble()
            val op = m.groupValues[2]
            val b = m.groupValues[3].toDouble()
            val ans = when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (b != 0.0) a / b else return "Cannot divide by zero."
                else -> return "Could not calculate that."
            }
            return "The answer is ${formatNum(ans)}."
        }
        return "Try saying calculate 15 percent of 2000, or 25 plus 40."
    }

    private fun formatNum(d: Double): String =
        if (d % 1.0 == 0.0) d.toLong().toString() else ((d * 100.0).roundToInt() / 100.0).toString()

    // --- Habit & Workout Streak Tracker ---
    fun logHabit(rawName: String): String {
        val name = rawName.trim().lowercase(Locale.getDefault())
        if (name.isEmpty()) return "Tell me which habit you completed."
        val today = dayFmt.format(Date())
        val map = readJsonObject(KEY_HABITS)
        val entry = map.optJSONObject(name) ?: JSONObject()
        val lastDay = entry.optString("lastDay", "")
        val streak = if (lastDay == today) entry.optInt("streak", 1) else entry.optInt("streak", 0) + 1
        entry.put("streak", streak).put("lastDay", today)
        map.put(name, entry)
        prefs.edit().putString(KEY_HABITS, map.toString()).apply()
        return "Logged $name. Streak is $streak day${if (streak == 1) "" else "s"}."
    }

    fun listHabits(): String {
        val map = readJsonObject(KEY_HABITS)
        val keys = map.keys().asSequence().toList()
        if (keys.isEmpty()) return "No habits logged yet. Say done workout to start a streak."
        val summary = keys.take(6).joinToString(", ") { k ->
            val st = map.optJSONObject(k)?.optInt("streak", 0) ?: 0
            "$k $st days"
        }
        return "Your habits: $summary."
    }

    // --- Bill & Warranty Vault ---
    fun addBill(name: String, amount: Double): String {
        val clean = name.trim()
        if (clean.isEmpty()) return "Tell me the bill name."
        val arr = readJsonArray(KEY_BILLS)
        arr.put(JSONObject().put("name", clean).put("amount", amount.coerceAtLeast(0.0)).put("ts", System.currentTimeMillis()))
        prefs.edit().putString(KEY_BILLS, arr.toString()).apply()
        return if (amount > 0) "Saved bill $clean for ₹${formatNum(amount)}." else "Saved bill $clean."
    }

    fun listBills(): String {
        val arr = readJsonArray(KEY_BILLS)
        if (arr.length() == 0) return "No bills saved yet."
        val list = buildList {
            for (i in 0 until arr.length().coerceAtMost(6)) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("name")
                val a = o.optDouble("amount", 0.0)
                add(if (a > 0) "$n ₹${formatNum(a)}" else n)
            }
        }
        return "Saved bills: ${list.joinToString(", ")}."
    }

    // --- Routine Modes ---
    fun applyRoutine(mode: String): String {
        val am = context.getSystemService(AudioManager::class.java)
        return when (mode.lowercase(Locale.getDefault())) {
            "night" -> {
                setFlashlight(false)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 2, 0)
                "Night mode activated. Low volume and flashlight off."
            }
            "driving" -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
                runCatching {
                    val mapIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                    if (mapIntent != null) {
                        mapIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(mapIntent)
                    }
                }
                "Driving mode on. Volume max and opening Maps."
            }
            else -> { // work mode
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0)
                "Work mode active. Quiet volume ready."
            }
        }
    }

    // --- Clipboard ---
    fun readClipboard(): String {
        val cm = context.getSystemService(ClipboardManager::class.java)
        val txt = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        return if (txt.isEmpty()) "Your clipboard is empty." else "Last copied: ${txt.take(160)}"
    }

    // --- Offline Indian Language Phrasebook ---
    fun translatePhrase(phraseRaw: String, langRaw: String): String {
        val p = phraseRaw.lowercase(Locale.getDefault()).trim()
        val l = langRaw.lowercase(Locale.getDefault()).trim()
        val dict = mapOf(
            "thank you" to mapOf("kannada" to "Dhanyavadagalu", "hindi" to "Dhanyavaad", "tamil" to "Nandri", "telugu" to "Dhanyavadalu", "malayalam" to "Nandi"),
            "hello" to mapOf("kannada" to "Namaskara", "hindi" to "Namaste", "tamil" to "Vanakkam", "telugu" to "Namaskaram", "malayalam" to "Namaskaram"),
            "how are you" to mapOf("kannada" to "Hegiddira", "hindi" to "Aap kaise hain", "tamil" to "Eppadi irukkeenga", "telugu" to "Ela unnaru", "malayalam" to "Sukhamano"),
            "good morning" to mapOf("kannada" to "Shubhodaya", "hindi" to "Suprabhat", "tamil" to "Kaalai vanakkam", "telugu" to "Shubhodayam", "malayalam" to "Suprabhatham"),
            "good night" to mapOf("kannada" to "Shubha ratri", "hindi" to "Shubh ratri", "tamil" to "Iravu vanakkam", "telugu" to "Shubha ratri", "malayalam" to "Shubha rathri"),
            "sorry" to mapOf("kannada" to "Kshamisi", "hindi" to "Maaf kijiye", "tamil" to "Mannikkavum", "telugu" to "Kshaminchandi", "malayalam" to "Kshamikkanam"),
            "water" to mapOf("kannada" to "Neeru", "hindi" to "Paani", "tamil" to "Thanneer", "telugu" to "Neellu", "malayalam" to "Vellam"),
            "yes" to mapOf("kannada" to "Haudu", "hindi" to "Haan", "tamil" to "Aamaam", "telugu" to "Avunu", "malayalam" to "Athe"),
            "no" to mapOf("kannada" to "Illa", "hindi" to "Nahi", "tamil" to "Illai", "telugu" to "Kaadu", "malayalam" to "Alla")
        )
        val entry = dict.entries.firstOrNull { p.contains(it.key) }
        val word = entry?.value?.entries?.firstOrNull { l.contains(it.key) }?.value
        return if (word != null) "${entry.key} in $l is $word."
        else "I don't have $p in $l in my offline phrasebook yet."
    }

    // --- Quick-Send Draft (WhatsApp or SMS) ---
    fun openQuickSendDraft(appRaw: String, contactName: String, message: String): String {
        val phone = PhoneController(context)
        val encMsg = Uri.encode(message.trim())
        val isWa = appRaw.contains("whatsapp", ignoreCase = true)
        return if (isWa) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?text=$encMsg")).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent) }.isSuccess
            if (ok) "Opened WhatsApp draft for $contactName." else "Could not open WhatsApp."
        } else {
            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                putExtra("sms_body", message.trim())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(smsIntent) }.isSuccess
            if (ok) "Opened SMS draft for $contactName." else "Could not open Messages."
        }
    }

    private fun readJsonArray(key: String): JSONArray {
        val raw = prefs.getString(key, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun readJsonObject(key: String): JSONObject {
        val raw = prefs.getString(key, null) ?: return JSONObject()
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    companion object {
        private const val PREFS_NAME = "jarvis_device_pack"
        private const val KEY_HABITS = "habits_json"
        private const val KEY_BILLS = "bills_json"
        private const val KEY_ACTIVE_TIMER_END = "active_timer_end_ms"
        private const val KEY_ACTIVE_TIMER_LABEL = "active_timer_label"
    }
}
