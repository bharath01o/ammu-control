package com.bharath.ammu

import java.util.Locale

sealed class VoiceIntent {
    data class OpenApp(val appName: String) : VoiceIntent()
    data class InstallApp(val appName: String) : VoiceIntent()
    data class OpenWebsite(val url: String) : VoiceIntent()
    data class SearchFDroid(val query: String) : VoiceIntent()
    data class SearchGitHub(val query: String) : VoiceIntent()
    data object OpenUnknownSourcesSettings : VoiceIntent()
    data class BuildWebsite(val description: String) : VoiceIntent()
    data class BuildApp(val description: String) : VoiceIntent()
    data class DrawShape(val shape: DrawableShape) : VoiceIntent()
    data class ClickLabel(val label: String) : VoiceIntent()
    data class TypeText(val text: String) : VoiceIntent()
    data object ReadScreen : VoiceIntent()
    data object PressEnter : VoiceIntent()
    data class RunAction(val action: MacroAction) : VoiceIntent()
    data class RunMacro(val macro: ControlMacro) : VoiceIntent()
    data object BeginAutoScroll : VoiceIntent()
    data object HaltAll : VoiceIntent()
    data object EnableDock : VoiceIntent()
    data object DisableDock : VoiceIntent()
    data class Unmatched(val text: String) : VoiceIntent()
}

object VoiceCommandParser {

    private val allWakePrefixes = listOf(
        "hey ammu", "ok ammu", "hello ammu", "ammu",
        "ಹೇ ಅಮ್ಮು", "ಅಮ್ಮು",
        "हे अम्मू", "अम्मू", "अम्मु",
        "அம்மு", "అమ్ము", "അമ്മു"
    )

    private val chainSplitRegex = Regex(
        "\\s+(?:and then|after that|then|and|ಮತ್ತು|ನಂತರ|और फिर|और|फिर|மற்றும்|మరియు|പിന്നെ)\\s+|\\s*,\\s*",
        RegexOption.IGNORE_CASE
    )

    fun stripWakeWord(raw: String): String {
        var norm = raw.trim()
        val lower = norm.lowercase(Locale.getDefault())
        for (wake in allWakePrefixes) {
            if (lower.startsWith(wake)) {
                norm = norm.substring(wake.length).trim().trimStart(',', ':', '-', ' ')
                break
            }
        }
        return norm
    }

    fun parseChain(spoken: String, macros: List<ControlMacro>): List<VoiceIntent> {
        val cleaned = stripWakeWord(spoken)
        if (cleaned.isEmpty()) return listOf(VoiceIntent.Unmatched(spoken))

        val parts = cleaned.split(chainSplitRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (parts.size <= 1) return listOf(parse(cleaned, macros))
        return parts.map { parse(it, macros) }
    }

    fun parse(spoken: String, macros: List<ControlMacro>): VoiceIntent {
        val cleaned = stripWakeWord(spoken)
        val norm = cleaned.lowercase(Locale.getDefault()).trim()
        if (norm.isEmpty()) return VoiceIntent.Unmatched(spoken)

        // 1. Stop / cancel
        if (hasAny(norm, "stop scroll", "stop macro", "stop all", "stop", "cancel",
                "ನಿಲ್ಲಿಸು", "ನಿಲ್ಸು", "रोको", "रुक जाओ", "बंद करो", "நிறுத்து", "ఆపు", "നിർത്തൂ")) {
            return VoiceIntent.HaltAll
        }

        // 2. Draw a shape (Heart, Star, Circle, Square, Triangle, House, Smiley, Spiral, Flower)
        if (hasAny(norm, "draw", "sketch", "ಚಿತ್ರ ಬಿಡಿಸು", "ಬಿಡಿಸು", "बनाओ", "ड्रॉ", "चित्र", "வரை", "గీయి", "വരയ്ക്കൂ")) {
            val shape = DrawableShape.fromText(norm) ?: DrawableShape.HEART
            return VoiceIntent.DrawShape(shape)
        }

        // 2a. Build a website or web app locally
        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "build a website for ", "build website for ", "build a website ", "build website ",
                "create a website for ", "create website for ", "create a website ", "create website ",
                "make a website for ", "make website for ", "make a website ", "make website ",
                "build a web app for ", "build web app ", "create web app ",
                "ವೆಬ್‌ಸೈಟ್ ಮಾಡು ", "वेबसाइट बनाओ "
            ),
            suffixes = listOf(" website", " web app", " ವೆಬ್‌ಸೈಟ್ ಮಾಡು", " वेबसाइट बनाओ")
        )?.let { return VoiceIntent.BuildWebsite(it) }

        if (hasAny(norm, "build a website", "create a website", "make a website", "build website")) {
            return VoiceIntent.BuildWebsite("My Custom Site")
        }

        // 2b. Build an Android app (opens installed code editor or Play Store)
        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "build an app for ", "build app for ", "build an app ", "build app ",
                "create an app for ", "create app for ", "create an app ", "create app ",
                "make an app for ", "make app for ", "make an app ", "make app ",
                "ಆಪ್ ಮಾಡು ", "ऐप बनाओ "
            ),
            suffixes = listOf(" ಆಪ್ ಮಾಡು", " ऐप बनाओ")
        )?.let { return VoiceIntent.BuildApp(it) }

        if (hasAny(norm, "build an app", "create an app", "make an app", "build app")) {
            return VoiceIntent.BuildApp("My Android App")
        }

        // 3. Install / Download app via Play Store
        extractTarget(
            cleaned, norm,
            prefixes = listOf("install ", "download ", "get app ", "ಇನ್‌ಸ್ಟಾಲ್ ", "ಡೌನ್‌ಲೋಡ್ ", "इंस्टॉल ", "डाउनलोड "),
            suffixes = listOf(" ಇನ್‌ಸ್ಟಾಲ್ ಮಾಡು", " ಡೌನ್‌ಲೋಡ್ ಮಾಡು", " इंस्टॉल करो", " डाउनलोड करो")
        )?.let { return VoiceIntent.InstallApp(it) }

        // 3a. Unknown apps settings shortcut
        if (hasAny(norm, "unknown apps", "unknown sources", "install permission", "sideload setting")) {
            return VoiceIntent.OpenUnknownSourcesSettings
        }

        // 3b. F-Droid & GitHub open-source app searches
        extractTarget(
            cleaned, norm,
            prefixes = listOf("search fdroid for ", "search f-droid for ", "fdroid ", "f-droid ", "from fdroid ", "from f-droid "),
            suffixes = listOf(" on fdroid", " on f-droid", " from fdroid")
        )?.let { return VoiceIntent.SearchFDroid(it) }

        extractTarget(
            cleaned, norm,
            prefixes = listOf("search github for ", "github release ", "github ", "from github "),
            suffixes = listOf(" on github", " from github")
        )?.let { return VoiceIntent.SearchGitHub(it) }

        // 3c. Open website URL
        extractTarget(
            cleaned, norm,
            prefixes = listOf("open website ", "go to website ", "browse to ", "open site ", "go to "),
            suffixes = emptyList()
        )?.let { return VoiceIntent.OpenWebsite(it) }

        // 3d. Direct domain spoke (e.g., "open example.com")
                val domainPattern = Regex("^(?:open|visit|launch)\\s+([a-z0-9-]+\\.[a-z]{2,}(?:/\\S*)?)$", RegexOption.IGNORE_CASE)
        domainPattern.find(cleaned)?.let { m ->
            return VoiceIntent.OpenWebsite(m.groupValues[1])
        }

        // 4. Read screen aloud
        if (hasAny(norm, "read screen", "what is on screen", "what's on screen", "read text", "read page", "read",
                "ಸ್ಕ್ರೀನ್ ಓದು", "ಓದು", "स्क्रीन पढ़ो", "पढ़ो", "படித்து", "படி", "చదువు", "വായിക്കൂ")) {
            return VoiceIntent.ReadScreen
        }

        // 5. Auto-scroll
        if (hasAny(norm, "auto scroll", "start scrolling", "keep scrolling", "scroll loop",
                "ಆಟೋ ಸ್ಕ್ರೋಲ್", "ऑटो स्क्रॉल", "தானியங்கி")) {
            return VoiceIntent.BeginAutoScroll
        }

        // 6. Floating dock toggle
        if (hasAny(norm, "hide dock", "close dock", "hide bubble", "ಡಾಕ್ ಮುಚ್ಚು", "डॉक बंद")) {
            return VoiceIntent.DisableDock
        }
        if (hasAny(norm, "show dock", "open dock", "launch dock", "show bubble", "ಡಾಕ್ ತೆರೆ", "डॉक खोलो")) {
            return VoiceIntent.EnableDock
        }

        // 7. Open / Launch any app by name
        extractTarget(
            cleaned, norm,
            prefixes = listOf("open ", "launch ", "start app ", "ತೆರೆ ", "ಖೋಲ್ ", "खोलो ", "चालू करो ", "திற ", "తెరువు ", "തുറക്കൂ "),
            suffixes = listOf(" ತೆರೆ", " ತೆರೆಯಿರಿ", " ಓಪನ್ ಮಾಡು", " खोलो", " खोलिए", " ओपन करो", " திற", " திறக்கவும்", " తెరువు", " തുറക്കൂ")
        )?.let { return VoiceIntent.OpenApp(it) }

        // 8. Click / Tap button by text label inside current app
        extractTarget(
            cleaned, norm,
            prefixes = listOf("click on ", "tap on ", "click ", "tap ", "press ", "ಕ್ಲಿಕ್ ", "ಒತ್ತು ", "क्लिक करो ", "दबाओ ", "தட்டு ", "క్లిక్ ", "ക്ലിക്ക് "),
            suffixes = listOf(" ಕ್ಲಿಕ್ ಮಾಡು", " ಒತ್ತು", " पर क्लिक करो", " दबाओ", " क्लिक करो", " அழுத்து", " నొక్కు", " അമർത്തൂ")
        )?.let { target ->
            val low = target.lowercase(Locale.getDefault())
            if (low == "enter" || low == "send" || low == "submit") {
                return VoiceIntent.PressEnter
            }
            return VoiceIntent.ClickLabel(target)
        }

        // 9. Type text into focused field
        extractTarget(
            cleaned, norm,
            prefixes = listOf("type ", "write ", "enter text ", "ಟೈಪ್ ", "ಬರೆ ", "टाइप करो ", "लिखो ", "தட்டச்சு ", "టైప్ ", "ടൈപ്പ് "),
            suffixes = listOf(" ಟೈಪ್ ಮಾಡು", " ಬರೆ", " टाइप करो", " लिखो")
        )?.let { return VoiceIntent.TypeText(it) }

        // 10. Press Enter / Send
        if (hasAny(norm, "press enter", "hit enter", "send message", "send", "ಕಳಿಸು", "भेजो", "அனுப்பு", "పంపు", "അയക്കൂ")) {
            return VoiceIntent.PressEnter
        }

        // 11. Match saved macros by name
        val macroQuery = norm.removePrefix("run ").removePrefix("start ").trim()
        macros.firstOrNull { m ->
            val key = m.name.lowercase(Locale.getDefault())
            macroQuery == key || norm.contains(key)
        }?.let { return VoiceIntent.RunMacro(it) }

        // 12. System controls & gestures in English + Indian languages
        val actionMap: List<Pair<List<String>, MacroAction>> = listOf(
            listOf("screenshot", "screen shot", "capture", "ಸ್ಕ್ರೀನ್ ಶಾಟ್", "स्क्रीनशॉट", "ஸ்கிரீன்ஷாட்", "స్క్రీన్ షాట్", "സ്ക്രീൻഷോട്ട്") to MacroAction.SCREENSHOT,
            listOf("quick settings", "control panel", "ಕ್ವಿಕ್ ಸೆಟ್ಟಿಂಗ್ಸ್", "क्विक सेटिंग्स") to MacroAction.QUICK_SETTINGS,
            listOf("notification", "notif", "shade", "ನೋಟಿಫಿಕೇಶನ್", "नोटिफिकेशन", "அறிவிப்பு", "నోటిఫికేషన్") to MacroAction.NOTIFICATIONS,
            listOf("lock screen", "lock phone", "sleep", "lock", "ಲಾಕ್", "लॉक", "பூட்டு", "లాక్", "ലോക്ക്") to MacroAction.LOCK_SCREEN,
            listOf("power menu", "restart", "power", "ಪವರ್", "पावर") to MacroAction.POWER_DIALOG,
            listOf("split screen", "split view", "split", "ಸ್ಪ್ಲಿಟ್", "स्प्लिट") to MacroAction.SPLIT_SCREEN,
            listOf("all apps", "app drawer", "apps", "ಎಲ್ಲಾ ಆಪ್", "सभी ऐप") to MacroAction.ALL_APPS,
            listOf("recent apps", "recents", "switcher", "overview", "ರೀಸೆಂಟ್", "रीसेंट") to MacroAction.RECENTS,
            listOf("double tap", "double click", "ಡಬಲ್ ಟ್ಯಾಪ್", "डबल टैप") to MacroAction.DOUBLE_TAP,
            listOf("swipe up", "scroll up", "next reel", "next video", "up", "ಮೇಲೆ", "ऊपर", "மேலே", "పైకి", "മുകളിലേക്ക്") to MacroAction.SWIPE_UP,
            listOf("swipe down", "scroll down", "previous video", "down", "ಕೆಳಗೆ", "नीचे", "கீழே", "కిందికి", "താഴേക്ക്") to MacroAction.SWIPE_DOWN,
            listOf("swipe left", "scroll left", "left", "ಎಡಕ್ಕೆ", "बाएं", "இடது", "ఎడమ") to MacroAction.SWIPE_LEFT,
            listOf("swipe right", "scroll right", "right", "ಬಲಕ್ಕೆ", "दाएं", "வலது", "కుడి") to MacroAction.SWIPE_RIGHT,
            listOf("go home", "home screen", "home", "ಹೋಮ್", "होम", "முகப்பு", "హోమ్", "ഹോം") to MacroAction.HOME,
            listOf("go back", "back", "ಹಿಂದೆ", "पीछे", "वापस", "பின்", "వెనక్కి", "പിന്നിലേക്ക്") to MacroAction.BACK
        )

        for ((keys, action) in actionMap) {
            if (keys.any { norm.contains(it) }) return VoiceIntent.RunAction(action)
        }
        return VoiceIntent.Unmatched(cleaned)
    }

    private fun extractTarget(
        original: String,
        lower: String,
        prefixes: List<String>,
        suffixes: List<String>
    ): String? {
        for (p in prefixes) {
            if (lower.startsWith(p)) {
                val rest = original.substring(p.length).trim()
                if (rest.isNotEmpty()) return rest
            }
        }
        for (s in suffixes) {
            if (lower.endsWith(s)) {
                val rest = original.substring(0, original.length - s.length).trim()
                if (rest.isNotEmpty()) return rest
            }
        }
        return null
    }

    private fun hasAny(value: String, vararg terms: String): Boolean =
        terms.any { value.contains(it) }
}
