package com.bharath.ammu

import org.json.JSONObject
import java.util.UUID

data class AppGestureProfile(
    val id: String = UUID.randomUUID().toString(),
    val appName: String,
    val packageName: String,
    val swipeDurationMs: Long = 300L,
    val swipeDistancePct: Int = 55,
    val autoScrollIntervalMs: Long = 2500L,
    val enabled: Boolean = true
) {
    fun summaryText(): String =
        "${swipeDurationMs}ms • ${swipeDistancePct}% dist • ${String.format("%.1f", autoScrollIntervalMs / 1000f)}s scroll"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("appName", appName)
        put("packageName", packageName)
        put("swipeDurationMs", swipeDurationMs)
        put("swipeDistancePct", swipeDistancePct)
        put("autoScrollIntervalMs", autoScrollIntervalMs)
        put("enabled", enabled)
    }

    companion object {
        fun fromJson(obj: JSONObject): AppGestureProfile = AppGestureProfile(
            id = obj.optString("id", UUID.randomUUID().toString()),
            appName = obj.optString("appName", "Custom App"),
            packageName = obj.optString("packageName", "").trim(),
            swipeDurationMs = obj.optLong("swipeDurationMs", 300L).coerceIn(100L, 1000L),
            swipeDistancePct = obj.optInt("swipeDistancePct", 55).coerceIn(20, 90),
            autoScrollIntervalMs = obj.optLong("autoScrollIntervalMs", 2500L).coerceIn(600L, 10000L),
            enabled = obj.optBoolean("enabled", true)
        )

        fun defaultProfiles(): List<AppGestureProfile> = listOf(
            AppGestureProfile(
                id = "profile-instagram",
                appName = "Instagram Reels",
                packageName = "com.instagram.android",
                swipeDurationMs = 180L,
                swipeDistancePct = 70,
                autoScrollIntervalMs = 3000L,
                enabled = true
            ),
            AppGestureProfile(
                id = "profile-youtube",
                appName = "YouTube Shorts",
                packageName = "com.google.android.youtube",
                swipeDurationMs = 200L,
                swipeDistancePct = 68,
                autoScrollIntervalMs = 3500L,
                enabled = true
            ),
            AppGestureProfile(
                id = "profile-chrome",
                appName = "Chrome Reading",
                packageName = "com.android.chrome",
                swipeDurationMs = 420L,
                swipeDistancePct = 48,
                autoScrollIntervalMs = 4000L,
                enabled = true
            )
        )
    }
}
