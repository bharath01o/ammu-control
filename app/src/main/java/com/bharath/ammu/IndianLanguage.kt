package com.bharath.ammu

import java.util.Locale

enum class IndianLanguage(
    val bcp47: String,
    val shortLabel: String,
    val nativeLabel: String,
    val promptText: String,
    val wakeWords: List<String>
) {
    ENGLISH(
        bcp47 = "en-IN",
        shortLabel = "EN",
        nativeLabel = "English (IN)",
        promptText = "Say \"Ammu\" + command (e.g. open WhatsApp, click Send, read screen)",
        wakeWords = listOf("ammu", "hey ammu", "ok ammu", "hello ammu")
    ),
    KANNADA(
        bcp47 = "kn-IN",
        shortLabel = "ಕನ್ನಡ",
        nativeLabel = "ಕನ್ನಡ (Kannada)",
        promptText = "ಹೇಳಿ: \"ಅಮ್ಮು\" + ಆಜ್ಞೆ (ಉದಾ: WhatsApp ತೆರೆ, ಓದು, ಕೆಳಗೆ)",
        wakeWords = listOf("ಅಮ್ಮು", "ammu", "ಹೇ ಅಮ್ಮು")
    ),
    HINDI(
        bcp47 = "hi-IN",
        shortLabel = "हिन्दी",
        nativeLabel = "हिन्दी (Hindi)",
        promptText = "बोलें: \"अम्मू\" + कमांड (जैसे: WhatsApp खोलो, स्क्रीन पढ़ो)",
        wakeWords = listOf("अम्मू", "अम्मु", "ammu", "हे अम्मू")
    ),
    TAMIL(
        bcp47 = "ta-IN",
        shortLabel = "தமிழ்",
        nativeLabel = "தமிழ் (Tamil)",
        promptText = "சொல்லுங்கள்: \"அம்மு\" + கட்டளை (எ.கா: WhatsApp திற, படி)",
        wakeWords = listOf("அம்மு", "ammu")
    ),
    TELUGU(
        bcp47 = "te-IN",
        shortLabel = "తెలుగు",
        nativeLabel = "తెలుగు (Telugu)",
        promptText = "చెప్పండి: \"అమ్ము\" + ఆజ్ఞ (ఉదా: WhatsApp తెరువు, చదువు)",
        wakeWords = listOf("అమ్ము", "ammu")
    ),
    MALAYALAM(
        bcp47 = "ml-IN",
        shortLabel = "മലയാളം",
        nativeLabel = "മലയാളം (Malayalam)",
        promptText = "പറയൂ: \"അമ്മു\" + ആജ്ഞ (ഉദാ: WhatsApp തുറക്കൂ, വായിക്കൂ)",
        wakeWords = listOf("അമ്മു", "ammu")
    );

    fun toLocale(): Locale = Locale.forLanguageTag(bcp47)

    companion object {
        fun fromTag(tag: String?): IndianLanguage =
            entries.firstOrNull { it.bcp47.equals(tag, ignoreCase = true) } ?: ENGLISH
    }
}
