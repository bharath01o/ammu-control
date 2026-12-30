package com.bharath.ammu

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Local persistent memory engine for Jarvis (zero SDK tokens, 100% on-device).
 * Stores facts the user asks Jarvis to remember, plus last app & last called contact.
 */
class JarvisMemory(context: Context) {

    data class MemoryItem(val id: Long, val text: String, val timestamp: Long)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(rawFact: String): MemoryItem {
        val cleaned = rawFact.trim()
        val list = getAll().toMutableList()
        val item = MemoryItem(
            id = System.currentTimeMillis(),
            text = cleaned,
            timestamp = System.currentTimeMillis()
        )
        list.add(0, item)
        while (list.size > MAX_ITEMS) list.removeLast()
        persist(list)
        return item
    }

    fun getAll(): List<MemoryItem> {
        val json = prefs.getString(KEY_ITEMS, "[]") ?: "[]"
        val out = mutableListOf<MemoryItem>()
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    MemoryItem(
                        id = o.optLong("id", i.toLong()),
                        text = o.optString("text", ""),
                        timestamp = o.optLong("ts", 0L)
                    )
                )
            }
        }
        return out.filter { it.text.isNotBlank() }
    }

    fun search(query: String): List<MemoryItem> {
        val q = query.lowercase(Locale.getDefault()).trim()
        val stopWords = setOf("my", "the", "is", "are", "was", "a", "an", "of", "about", "what", "who", "where", "when")
        val tokens = q.split(Regex("\\s+")).filter { it.length >= 2 && it !in stopWords }
        if (tokens.isEmpty()) return getAll().take(5)

        return getAll()
            .map { item ->
                val low = item.text.lowercase(Locale.getDefault())
                val score = when {
                    low.contains(q) -> 100
                    else -> tokens.count { low.contains(it) } * 20
                }
                item to score
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    fun forget(query: String): Int {
        val matches = search(query).map { it.id }.toSet()
        if (matches.isEmpty()) return 0
        val kept = getAll().filterNot { it.id in matches }
        persist(kept)
        return matches.size
    }

    fun clearAll() {
        persist(emptyList())
    }

    fun recordLastApp(label: String) {
        prefs.edit().putString(KEY_LAST_APP, label).apply()
    }

    fun getLastApp(): String? = prefs.getString(KEY_LAST_APP, null)?.takeIf { it.isNotBlank() }

    fun recordLastCalled(name: String, number: String) {
        prefs.edit()
            .putString(KEY_LAST_CALL_NAME, name)
            .putString(KEY_LAST_CALL_NUMBER, number)
            .apply()
    }

    fun getLastCalledName(): String? = prefs.getString(KEY_LAST_CALL_NAME, null)?.takeIf { it.isNotBlank() }

    private fun persist(list: List<MemoryItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("ts", item.timestamp)
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_memory_prefs"
        private const val KEY_ITEMS = "memory_items"
        private const val KEY_LAST_APP = "last_app"
        private const val KEY_LAST_CALL_NAME = "last_call_name"
        private const val KEY_LAST_CALL_NUMBER = "last_call_number"
        private const val MAX_ITEMS = 200
    }
}
