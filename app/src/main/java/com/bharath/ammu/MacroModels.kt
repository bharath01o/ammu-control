package com.bharath.ammu

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class MacroAction(val label: String, val shortLabel: String) {
    HOME("Home", "Home"),
    BACK("Back", "Back"),
    RECENTS("Recents", "Recents"),
    NOTIFICATIONS("Notifications", "Notif"),
    QUICK_SETTINGS("Quick Settings", "QS"),
    LOCK_SCREEN("Lock Screen", "Lock"),
    POWER_DIALOG("Power Menu", "Power"),
    SCREENSHOT("Screenshot", "Shot"),
    SPLIT_SCREEN("Split Screen", "Split"),
    ALL_APPS("All Apps", "Apps"),
    SWIPE_UP("Swipe Up", "Up"),
    SWIPE_DOWN("Swipe Down", "Down"),
    SWIPE_LEFT("Swipe Left", "Left"),
    SWIPE_RIGHT("Swipe Right", "Right"),
    DOUBLE_TAP("Double Tap Center", "2xTap"),
    DELAY("Wait / Delay", "Wait");

    companion object {
        fun fromName(name: String): MacroAction =
            entries.firstOrNull { it.name == name } ?: HOME
    }
}

data class MacroStep(
    val action: MacroAction,
    val delayMs: Long = 350L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("action", action.name)
        put("delayMs", delayMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): MacroStep = MacroStep(
            action = MacroAction.fromName(obj.optString("action", MacroAction.HOME.name)),
            delayMs = obj.optLong("delayMs", 350L).coerceIn(50L, 10000L)
        )
    }
}

data class ControlMacro(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val steps: List<MacroStep>,
    val repeatCount: Int = 1
) {
    fun summaryText(): String {
        val preview = steps.take(4).joinToString(" → ") {
            if (it.action == MacroAction.DELAY) "${it.delayMs}ms" else it.action.shortLabel
        }
        val suffix = if (steps.size > 4) " → +${steps.size - 4}" else ""
        val rep = if (repeatCount > 1) " (×$repeatCount)" else ""
        return preview + suffix + rep
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("repeatCount", repeatCount)
        put("steps", JSONArray().apply {
            steps.forEach { put(it.toJson()) }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): ControlMacro {
            val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
            val list = buildList {
                for (i in 0 until stepsArr.length()) {
                    val stepObj = stepsArr.optJSONObject(i) ?: continue
                    add(MacroStep.fromJson(stepObj))
                }
            }
            return ControlMacro(
                id = obj.optString("id", UUID.randomUUID().toString()),
                name = obj.optString("name", "Untitled Macro"),
                steps = list,
                repeatCount = obj.optInt("repeatCount", 1).coerceIn(1, 20)
            )
        }

        fun defaultMacros(): List<ControlMacro> = listOf(
            ControlMacro(
                id = "starter-morning",
                name = "Quick Check",
                steps = listOf(
                    MacroStep(MacroAction.HOME, 350L),
                    MacroStep(MacroAction.NOTIFICATIONS, 300L)
                ),
                repeatCount = 1
            ),
            ControlMacro(
                id = "starter-reader",
                name = "Auto-Reader ×3",
                steps = listOf(
                    MacroStep(MacroAction.SWIPE_UP, 1800L)
                ),
                repeatCount = 3
            ),
            ControlMacro(
                id = "starter-clean",
                name = "Clear Back Home",
                steps = listOf(
                    MacroStep(MacroAction.BACK, 200L),
                    MacroStep(MacroAction.BACK, 200L),
                    MacroStep(MacroAction.HOME, 250L)
                ),
                repeatCount = 1
            )
        )
    }
}

data class ActionLogEntry(
    val timestamp: String,
    val label: String,
    val success: Boolean
)
