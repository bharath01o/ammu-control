package com.bharath.ammu

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExpenseItem(
    val amount: Double,
    val note: String,
    val dayKey: String,
    val timestampMs: Long
)

data class SubscriptionItem(
    val name: String,
    val amount: Double,
    val timestampMs: Long
)

data class ReminderItem(
    val text: String,
    val timestampMs: Long
)

/**
 * Local zero-token, zero-API-key personal productivity pack inspired by Muse:
 * - Expense & budget ledger (voice-logged, daily & monthly totals)
 * - Subscription tracker
 * - Local reminders
 * - Spoken daily briefing
 * - Direct Indian quick-commerce & shopping voice shortcuts
 */
class MuseLocalPack(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val monthFmt = SimpleDateFormat("yyyy-MM", Locale.US)
    private val prettyDateFmt = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())

    // --- Expenses ---

    fun logExpense(amount: Double, note: String): String {
        if (amount <= 0.0) return "Please tell me a valid amount."
        val cleanNote = note.trim().ifEmpty { "expense" }
        val now = System.currentTimeMillis()
        val arr = readJsonArray(KEY_EXPENSES)
        arr.put(
            JSONObject()
                .put("amount", amount)
                .put("note", cleanNote)
                .put("dayKey", dayFmt.format(Date(now)))
                .put("ts", now)
        )
        prefs.edit().putString(KEY_EXPENSES, arr.toString()).apply()
        val today = todayTotal()
        return "Logged ${formatRupees(amount)} for $cleanNote. Today's total is ${formatRupees(today)}."
    }

    fun getExpenses(): List<ExpenseItem> {
        val arr = readJsonArray(KEY_EXPENSES)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ExpenseItem(
                        amount = o.optDouble("amount", 0.0),
                        note = o.optString("note", "expense"),
                        dayKey = o.optString("dayKey", ""),
                        timestampMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }

    fun todayTotal(): Double {
        val today = dayFmt.format(Date())
        return getExpenses().filter { it.dayKey == today }.sumOf { it.amount }
    }

    fun monthTotal(): Double {
        val month = monthFmt.format(Date())
        return getExpenses().filter { it.dayKey.startsWith(month) }.sumOf { it.amount }
    }

    fun spendingSummary(): String {
        val all = getExpenses()
        if (all.isEmpty()) return "You have no logged expenses yet."
        val today = todayTotal()
        val month = monthTotal()
        val recent = all.takeLast(3).reversed().joinToString(", ") {
            "${formatRupees(it.amount)} on ${it.note}"
        }
        return "Today you spent ${formatRupees(today)}. This month total is ${formatRupees(month)}. Recent: $recent."
    }

    fun clearExpenses(): String {
        prefs.edit().remove(KEY_EXPENSES).apply()
        return "Cleared all logged expenses."
    }

    // --- Subscriptions ---

    fun addSubscription(name: String, amount: Double): String {
        val clean = name.trim()
        if (clean.isEmpty()) return "Please tell me the subscription name."
        val arr = readJsonArray(KEY_SUBS)
        arr.put(
            JSONObject()
                .put("name", clean)
                .put("amount", amount.coerceAtLeast(0.0))
                .put("ts", System.currentTimeMillis())
        )
        prefs.edit().putString(KEY_SUBS, arr.toString()).apply()
        return if (amount > 0) {
            "Saved subscription $clean at ${formatRupees(amount)}."
        } else {
            "Saved subscription $clean."
        }
    }

    fun getSubscriptions(): List<SubscriptionItem> {
        val arr = readJsonArray(KEY_SUBS)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    SubscriptionItem(
                        name = o.optString("name", ""),
                        amount = o.optDouble("amount", 0.0),
                        timestampMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }

    fun subscriptionsSummary(): String {
        val subs = getSubscriptions()
        if (subs.isEmpty()) return "No subscriptions saved yet."
        val total = subs.sumOf { it.amount }
        val names = subs.take(6).joinToString(", ") {
            if (it.amount > 0) "${it.name} ${formatRupees(it.amount)}" else it.name
        }
        return if (total > 0) {
            "You have ${subs.size} subscriptions totaling ${formatRupees(total)}: $names."
        } else {
            "You have ${subs.size} subscriptions: $names."
        }
    }

    // --- Reminders ---

    fun addReminder(text: String): String {
        val clean = text.trim()
        if (clean.isEmpty()) return "What should I remind you about?"
        val arr = readJsonArray(KEY_REMINDERS)
        arr.put(
            JSONObject()
                .put("text", clean)
                .put("ts", System.currentTimeMillis())
        )
        prefs.edit().putString(KEY_REMINDERS, arr.toString()).apply()
        return "Reminder saved: $clean."
    }

    fun getReminders(): List<ReminderItem> {
        val arr = readJsonArray(KEY_REMINDERS)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(ReminderItem(o.optString("text", ""), o.optLong("ts", 0L)))
            }
        }
    }

    fun remindersSummary(): String {
        val list = getReminders()
        if (list.isEmpty()) return "You have no saved reminders."
        return "You have ${list.size} reminders: " + list.take(5).joinToString(". ") { it.text } + "."
    }

    fun clearReminders(): String {
        prefs.edit().remove(KEY_REMINDERS).apply()
        return "Cleared all reminders."
    }

    // --- Daily Briefing ---

    fun buildBriefing(memory: JarvisMemory, phone: PhoneController): String {
        val parts = mutableListOf<String>()
        parts += "Good day. Today is ${prettyDateFmt.format(Date())}."

        val reminders = getReminders()
        if (reminders.isNotEmpty()) {
            parts += "You have ${reminders.size} reminders. Top one: ${reminders.first().text}."
        }

        val today = todayTotal()
        if (today > 0.0) {
            parts += "Today's logged spending is ${formatRupees(today)}."
        }

        val subs = getSubscriptions()
        if (subs.isNotEmpty()) {
            parts += "Tracking ${subs.size} active subscriptions."
        }

        val mems = memory.getAll()
        if (mems.isNotEmpty()) {
            parts += "Remembered note: ${mems.first().text}."
        }

        val missed = phone.readCallLogSummary("missed")
        if (!missed.spokenMessage.contains("permission", ignoreCase = true) &&
            !missed.spokenMessage.contains("No missed", ignoreCase = true)
        ) {
            parts += missed.spokenMessage
        }

        if (parts.size == 1) {
            parts += "Everything looks clear. Say remind me, spent, call, or open any app anytime."
        }
        return parts.joinToString(" ")
    }

    // --- Indian Quick-Commerce & Shopping Voice Shortcuts ---

    fun openCommerceSearch(platformRaw: String, queryRaw: String): String {
        val p = platformRaw.lowercase(Locale.getDefault()).trim()
        val q = queryRaw.trim()
        val enc = Uri.encode(q)

        val (name, pkg, searchUrl) = when {
            p.contains("blinkit") -> Triple(
                "Blinkit",
                "com.grofers.customerapp",
                if (q.isNotEmpty()) "https://blinkit.com/s/?q=$enc" else "https://blinkit.com/"
            )
            p.contains("instamart") || p.contains("swiggy") -> Triple(
                "Swiggy",
                "in.swiggy.android",
                if (q.isNotEmpty()) "https://www.swiggy.com/search?query=$enc" else "https://www.swiggy.com/"
            )
            p.contains("zomato") -> Triple(
                "Zomato",
                "com.application.zomato",
                if (q.isNotEmpty()) "https://www.zomato.com/bangalore/restaurants?q=$enc" else "https://www.zomato.com/"
            )
            p.contains("bigbasket") || p.contains("bb") -> Triple(
                "BigBasket",
                "com.bigbasket.mobileapp",
                if (q.isNotEmpty()) "https://www.bigbasket.com/ps/?q=$enc" else "https://www.bigbasket.com/"
            )
            p.contains("flipkart") -> Triple(
                "Flipkart",
                "com.flipkart.android",
                if (q.isNotEmpty()) "https://www.flipkart.com/search?q=$enc" else "https://www.flipkart.com/"
            )
            else -> Triple(
                "Amazon",
                "in.amazon.mShop.android.shopping",
                if (q.isNotEmpty()) "https://www.amazon.in/s?k=$enc" else "https://www.amazon.in/"
            )
        }

        val urlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(urlIntent) }.isSuccess ||
            runCatching {
                val appIntent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
                appIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(appIntent)
                true
            }.getOrDefault(false)

        return if (launched) {
            if (q.isNotEmpty()) "Opening $name for $q." else "Opening $name."
        } else {
            "Could not open $name."
        }
    }

    private fun formatRupees(value: Double): String {
        return if (value % 1.0 == 0.0) "₹${value.toLong()}" else "₹${String.format(Locale.US, "%.2f", value)}"
    }

    private fun readJsonArray(key: String): JSONArray {
        val raw = prefs.getString(key, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    companion object {
        private const val PREFS_NAME = "jarvis_muse_local_pack"
        private const val KEY_EXPENSES = "expenses_json"
        private const val KEY_SUBS = "subscriptions_json"
        private const val KEY_REMINDERS = "reminders_json"
    }
}
