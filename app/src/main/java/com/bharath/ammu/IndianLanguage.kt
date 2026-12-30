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
        promptText = "Say \"Jarvis\" + command (e.g. open WhatsApp, close app, call Mom)",
        wakeWords = listOf(
            "hey jarvis", "ok jarvis", "okay jarvis", "hi jarvis", "hello jarvis",
            "jar vis", "jar vas", "jar sas", "char vis", "jar wish",
            "jarvis", "jarvish", "jarves", "jarvas", "jarsas", "jarwas",
            "jarbas", "jervis", "jarviz", "jarviss", "jarwis", "jarvys",
            "jaavis", "javis", "javes", "charvis", "garvis", "sarvis",
            "darvis", "jarvi", "jarvs"
        )
    ),
    KANNADA(
        bcp47 = "kn-IN",
        shortLabel = "ಕನ್ನಡ",
        nativeLabel = "ಕನ್ನಡ (Kannada)",
        promptText = "ಹೇಳಿ: \"ಜಾರ್ವಿಸ್\" + ಆಜ್ಞೆ (ಉದಾ: WhatsApp ತೆರೆ, ಮುಚ್ಚು, ಕರೆ ಮಾಡು)",
        wakeWords = listOf("ಹೇ ಜಾರ್ವಿಸ್", "ಜಾರ್ವಿಸ್", "ಜರ್ವಿಸ್", "jarvis", "hey jarvis")
    ),
    HINDI(
        bcp47 = "hi-IN",
        shortLabel = "हिन्दी",
        nativeLabel = "हिन्दी (Hindi)",
        promptText = "बोलें: \"जार्विस\" + कमांड (जैसे: WhatsApp खोलो, बंद करो, कॉल करो)",
        wakeWords = listOf("हे जार्विस", "ओके जार्विस", "जार्विस", "जर्विस", "jarvis", "hey jarvis")
    ),
    TAMIL(
        bcp47 = "ta-IN",
        shortLabel = "தமிழ்",
        nativeLabel = "தமிழ் (Tamil)",
        promptText = "சொல்லுங்கள்: \"ஜார்விஸ்\" + கட்டளை (எ.கா: WhatsApp திற, மூடு)",
        wakeWords = listOf("ஹே ஜார்விஸ்", "ஜார்விஸ்", "jarvis", "hey jarvis")
    ),
    TELUGU(
        bcp47 = "te-IN",
        shortLabel = "తెలుగు",
        nativeLabel = "తెలుగు (Telugu)",
        promptText = "చెప్పండి: \"జార్విస్\" + ఆజ్ఞ (ఉదా: WhatsApp తెరువు, మూసివేయి)",
        wakeWords = listOf("హే జార్విస్", "జార్విస్", "jarvis", "hey jarvis")
    ),
    MALAYALAM(
        bcp47 = "ml-IN",
        shortLabel = "മലയാളം",
        nativeLabel = "മലയാളം (Malayalam)",
        promptText = "പറയൂ: \"ജാർവിസ്\" + ആജ്ഞ (ഉദാ: WhatsApp തുറക്കൂ, അടയ്ക്കൂ)",
        wakeWords = listOf("ഹേ ജാർവിസ്", "ജാർവിസ്", "jarvis", "hey jarvis")
    );

    fun toLocale(): Locale = Locale.forLanguageTag(bcp47)

    companion object {
        fun fromTag(tag: String?): IndianLanguage =
            entries.firstOrNull { it.bcp47.equals(tag, ignoreCase = true) } ?: ENGLISH

        /** Detects the spoken Indian language automatically from Unicode script ranges. */
        fun detectFromText(text: String): IndianLanguage? {
            var kn = 0; var hi = 0; var ta = 0; var te = 0; var ml = 0; var latin = 0
            for (ch in text) {
                when (ch.code) {
                    in 0x0C80..0x0CFF -> kn++
                    in 0x0900..0x097F -> hi++
                    in 0x0B80..0x0BFF -> ta++
                    in 0x0C00..0x0C7F -> te++
                    in 0x0D00..0x0D7F -> ml++
                    in 0x0041..0x005A, in 0x0061..0x007A -> latin++
                }
            }
            val best = maxOf(kn, hi, ta, te, ml, latin)
            if (best == 0) return null
            return when (best) {
                kn -> KANNADA
                hi -> HINDI
                ta -> TAMIL
                te -> TELUGU
                ml -> MALAYALAM
                else -> ENGLISH
            }
        }
    }
}
