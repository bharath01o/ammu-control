package com.bharath.ammu

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

class ControlPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var swipeDurationMs: Long
        get() = prefs.getLong(KEY_SWIPE_DURATION, 300L).coerceIn(100L, 1000L)
        set(value) = prefs.edit().putLong(KEY_SWIPE_DURATION, value.coerceIn(100L, 1000L)).apply()

    var swipeDistancePct: Int
        get() = prefs.getInt(KEY_SWIPE_DISTANCE, 55).coerceIn(20, 90)
        set(value) = prefs.edit().putInt(KEY_SWIPE_DISTANCE, value.coerceIn(20, 90)).apply()

    var autoScrollIntervalMs: Long
        get() = prefs.getLong(KEY_AUTO_SCROLL_MS, 2500L).coerceIn(600L, 10000L)
        set(value) = prefs.edit().putLong(KEY_AUTO_SCROLL_MS, value.coerceIn(600L, 10000L)).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS, value).apply()

    var autoSwitchProfiles: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SWITCH_PROFILES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SWITCH_PROFILES, value).apply()

    var voiceLanguage: IndianLanguage
        get() = IndianLanguage.fromTag(prefs.getString(KEY_VOICE_LANG, IndianLanguage.ENGLISH.bcp47))
        set(value) = prefs.edit().putString(KEY_VOICE_LANG, value.bcp47).apply()

    var speakReplies: Boolean
        get() = prefs.getBoolean(KEY_SPEAK_REPLIES, true)
        set(value) = prefs.edit().putBoolean(KEY_SPEAK_REPLIES, value).apply()

    var upiGuardEnabled: Boolean
        get() = prefs.getBoolean(KEY_UPI_GUARD, true)
        set(value) = prefs.edit().putBoolean(KEY_UPI_GUARD, value).apply()

    var bubbleAlphaPct: Int
        get() = prefs.getInt(KEY_BUBBLE_ALPHA, 90).coerceIn(35, 100)
        set(value) = prefs.edit().putInt(KEY_BUBBLE_ALPHA, value.coerceIn(35, 100)).apply()

    var bubbleSizeDp: Int
        get() = prefs.getInt(KEY_BUBBLE_SIZE, 56).coerceIn(44, 72)
        set(value) = prefs.edit().putInt(KEY_BUBBLE_SIZE, value.coerceIn(44, 72)).apply()

    var bubbleX: Int
        get() = prefs.getInt(KEY_BUBBLE_X, -1)
        set(value) = prefs.edit().putInt(KEY_BUBBLE_X, value).apply()

    var noiseGateRmsDb: Float
        get() = prefs.getFloat(KEY_NOISE_GATE_RMS, 3.5f).coerceIn(1.5f, 8.0f)
        set(value) = prefs.edit().putFloat(KEY_NOISE_GATE_RMS, value.coerceIn(1.5f, 8.0f)).apply()

    var minConfidencePct: Int
        get() = prefs.getInt(KEY_MIN_CONFIDENCE_PCT, 45).coerceIn(20, 90)
        set(value) = prefs.edit().putInt(KEY_MIN_CONFIDENCE_PCT, value.coerceIn(20, 90)).apply()

    var bubbleY: Int
        get() = prefs.getInt(KEY_BUBBLE_Y, 110)
        set(value) = prefs.edit().putInt(KEY_BUBBLE_Y, value).apply()

    // --- Macros ---

    fun getMacros(): List<ControlMacro> {
        val raw = prefs.getString(KEY_MACROS, null) ?: return ControlMacro.defaultMacros().also {
            saveMacros(it)
        }
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(ControlMacro.fromJson(obj))
                }
            }
        } catch (_: Exception) {
            ControlMacro.defaultMacros()
        }
    }

    fun saveMacros(macros: List<ControlMacro>) {
        val arr = JSONArray().apply {
            macros.forEach { put(it.toJson()) }
        }
        prefs.edit().putString(KEY_MACROS, arr.toString()).apply()
    }

    fun addMacro(macro: ControlMacro) {
        val updated = getMacros().toMutableList().apply { add(0, macro) }
        saveMacros(updated)
    }

    fun deleteMacro(macroId: String) {
        val updated = getMacros().filterNot { it.id == macroId }
        saveMacros(updated)
    }

    // --- Per-App Gesture Profiles ---

    fun getAppProfiles(): List<AppGestureProfile> {
        val raw = prefs.getString(KEY_APP_PROFILES, null)
            ?: return AppGestureProfile.defaultProfiles().also { saveAppProfiles(it) }
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(AppGestureProfile.fromJson(obj))
                }
            }
        } catch (_: Exception) {
            AppGestureProfile.defaultProfiles()
        }
    }

    fun saveAppProfiles(profiles: List<AppGestureProfile>) {
        val arr = JSONArray().apply {
            profiles.forEach { put(it.toJson()) }
        }
        prefs.edit().putString(KEY_APP_PROFILES, arr.toString()).apply()
    }

    fun addOrUpdateProfile(profile: AppGestureProfile) {
        val current = getAppProfiles().toMutableList()
        val idx = current.indexOfFirst { it.packageName.equals(profile.packageName, ignoreCase = true) }
        if (idx >= 0) current[idx] = profile else current.add(0, profile)
        saveAppProfiles(current)
    }

    fun toggleProfileEnabled(profileId: String, enabled: Boolean) {
        val updated = getAppProfiles().map {
            if (it.id == profileId) it.copy(enabled = enabled) else it
        }
        saveAppProfiles(updated)
    }

    fun deleteProfile(profileId: String) {
        saveAppProfiles(getAppProfiles().filterNot { it.id == profileId })
    }

    fun findActiveProfileForPackage(pkg: String?): AppGestureProfile? {
        if (!autoSwitchProfiles || pkg.isNullOrBlank()) return null
        return getAppProfiles().firstOrNull {
            it.enabled && it.packageName.equals(pkg, ignoreCase = true)
        }
    }

    fun resetDefaults() {
        prefs.edit().clear().apply()
        saveMacros(ControlMacro.defaultMacros())
        saveAppProfiles(AppGestureProfile.defaultProfiles())
    }

    companion object {
        private const val PREFS_NAME = "ammu_control_prefs"
        private const val KEY_SWIPE_DURATION = "swipe_duration_ms"
        private const val KEY_SWIPE_DISTANCE = "swipe_distance_pct"
        private const val KEY_AUTO_SCROLL_MS = "auto_scroll_ms"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_AUTO_SWITCH_PROFILES = "auto_switch_profiles"
        private const val KEY_BUBBLE_ALPHA = "bubble_alpha_pct"
        private const val KEY_BUBBLE_SIZE = "bubble_size_dp"
        private const val KEY_BUBBLE_X = "bubble_x"
        private const val KEY_BUBBLE_Y = "bubble_y"
        private const val KEY_MACROS = "saved_macros_json"
        private const val KEY_APP_PROFILES = "app_gesture_profiles_json"
        private const val KEY_VOICE_LANG = "voice_language_bcp47"
        private const val KEY_SPEAK_REPLIES = "speak_replies_enabled"
        private const val KEY_UPI_GUARD = "upi_guard_enabled"
        private const val KEY_NOISE_GATE_RMS = "noise_gate_rms_db"
        private const val KEY_MIN_CONFIDENCE_PCT = "min_confidence_pct"
    }
}
