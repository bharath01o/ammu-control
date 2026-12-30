package com.bharath.ammu

import java.util.Locale

sealed class VoiceIntent {
    data class OpenApp(val appName: String) : VoiceIntent()
    data class CloseApp(val appName: String) : VoiceIntent()
    data object CloseCurrentApp : VoiceIntent()
    data object CloseAllApps : VoiceIntent()
    data object OpenLastApp : VoiceIntent()
    data class CallContact(val query: String) : VoiceIntent()
    data class CallLast(val filterType: String) : VoiceIntent()
    data class ReadCallLog(val filterType: String) : VoiceIntent()
    data object OpenCallLog : VoiceIntent()
    data object AnswerCall : VoiceIntent()
    data object EndCall : VoiceIntent()
    data class RememberFact(val fact: String) : VoiceIntent()
    data class RecallMemory(val query: String) : VoiceIntent()
    data object ListMemories : VoiceIntent()
    data class ForgetMemory(val query: String) : VoiceIntent()
    data object ClearMemories : VoiceIntent()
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
        "hey jarvis", "ok jarvis", "okay jarvis", "hi jarvis", "hello jarvis",
        "jarvis", "jarvish", "jarves", "jarvas", "javes",
        "ಹೇ ಜಾರ್ವಿಸ್", "ಜಾರ್ವಿಸ್", "ಜರ್ವಿಸ್",
        "हे जार्विस", "ओके जार्विस", "जार्विस", "जर्विस",
        "ஹே ஜார்விஸ்", "ஜார்விஸ்",
        "హే జార్విస్", "జార్విస్",
        "ഹേ ജാർവിസ്", "ജാർവിസ്"
    )

    private val chainSplitRegex = Regex(
        "\\s+(?:and then|after that|then|ಮತ್ತು|ನಂತರ|और फिर|फिर|மற்றும்|మరియు|പിന്നെ)\\s+",
        RegexOption.IGNORE_CASE
    )

    fun stripWakeWord(raw: String): String {
        var norm = raw.trim().trimStart(',', '.', '!', '?', ':', '-', ' ')
        val lower = norm.lowercase(Locale.getDefault())
        for (wake in allWakePrefixes) {
            if (lower == wake) return ""
            if (lower.startsWith(wake)) {
                val after = norm.substring(wake.length)
                val first = after.firstOrNull()
                if (first == null || !first.isLetterOrDigit()) {
                    norm = after.trim().trimStart(',', '.', '!', '?', ':', '-', ' ')
                    break
                }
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
        val norm = cleaned.lowercase(Locale.getDefault())
            .replace(Regex("[.!?]+$"), "")
            .trim()
        if (norm.isEmpty()) return VoiceIntent.Unmatched(spoken)

        if (hasAny(norm, "forget everything", "clear all memories", "clear memories", "delete all memories", "erase memory")) {
            return VoiceIntent.ClearMemories
        }
        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "remember that ", "remember ", "save to memory ", "save memory ",
                "memorize ", "keep in mind ", "note that ", "store memory ",
                "ನೆನಪಿಟ್ಟುಕೋ ", "याद रखो "
            ),
            suffixes = listOf(" ನೆನಪಿಟ್ಟುಕೋ", " याद रखो")
        )?.let { return VoiceIntent.RememberFact(it) }

        if (hasAny(norm, "what do you remember", "list memories", "show memories", "my memories", "all memories", "what did i tell you to remember")) {
            return VoiceIntent.ListMemories
        }
        extractTarget(
            cleaned, norm,
            prefixes = listOf("forget ", "delete memory ", "remove memory ", "ಮರೆತುಬಿಡು ", "भूल जाओ "),
            suffixes = listOf(" ಮರೆತುಬಿಡು", " भूल जाओ")
        )?.let { return VoiceIntent.ForgetMemory(it) }

        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "do you remember ", "recall ", "what is my ", "what was my ", "who is my ", "where is my ", "when is my ",
                "ನೆನಪಿದೆಯಾ ", "याद है "
            ),
            suffixes = emptyList()
        )?.let { return VoiceIntent.RecallMemory(it) }

        if (hasAny(norm, "answer call", "pick up call", "pick up", "accept call", "answer the phone", "ಕರೆ ಎತ್ತು", "कॉल उठाओ")) {
            return VoiceIntent.AnswerCall
        }
        if (hasAny(norm, "end call", "cut call", "hang up", "disconnect call", "decline call", "reject call", "ಕರೆ ಕಟ್ ಮಾಡು", "कॉल काटो")) {
            return VoiceIntent.EndCall
        }

        if (hasAny(norm, "open call list", "open call log", "show call log", "show call list", "open call history", "call history", "recent calls list")) {
            return VoiceIntent.OpenCallLog
        }
        if (hasAny(norm, "call back missed", "call last missed", "dial last missed", "redial missed")) {
            return VoiceIntent.CallLast("missed")
        }
        if (hasAny(norm, "call last incoming", "call back incoming", "redial incoming")) {
            return VoiceIntent.CallLast("incoming")
        }
        if (hasAny(norm, "call last outgoing", "redial last", "call last number", "call back", "redial", "call again", "ಮತ್ತೆ ಕರೆ ಮಾಡು", "दोबारा कॉल")) {
            return VoiceIntent.CallLast("any")
        }
        if (hasAny(norm, "read missed calls", "check missed calls", "missed calls", "who called me", "missed call list")) {
            return VoiceIntent.ReadCallLog("missed")
        }
        if (hasAny(norm, "read incoming calls", "incoming calls")) {
            return VoiceIntent.ReadCallLog("incoming")
        }
        if (hasAny(norm, "read outgoing calls", "outgoing calls")) {
            return VoiceIntent.ReadCallLog("outgoing")
        }
        if (hasAny(norm, "read call list", "read call log", "recent calls", "call list", "call log", "ಕಾಲ್ ಲಿಸ್ಟ್", "कॉल लिस्ट")) {
            return VoiceIntent.ReadCallLog("any")
        }

        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "please call ", "call to ", "call ", "dial ", "phone ", "ring ",
                "ಕರೆ ಮಾಡು ", "ಕಾಲ್ ಮಾಡು ", "कॉल करो ", "फ़ोन करो ", "फोन करो "
            ),
            suffixes = listOf(" ಗೆ ಕರೆ ಮಾಡು", " ಕರೆ ಮಾಡು", " ಕಾಲ್ ಮಾಡು", " को कॉल करो", " कॉल करो", " को फोन करो")
        )?.let { target ->
            val low = target.lowercase(Locale.getDefault())
            if (low == "back" || low == "again") return VoiceIntent.CallLast("any")
            return VoiceIntent.CallContact(target)
        }

        if (hasAny(norm, "close all apps", "close all", "clear all apps", "clear all", "clear recents", "kill all apps",
                "ಎಲ್ಲಾ ಆಪ್ ಮುಚ್ಚು", "सभी ऐप बंद करो", "सब बंद करो")) {
            return VoiceIntent.CloseAllApps
        }
        if (hasAny(norm, "close this app", "close current app", "close app", "exit app", "quit app", "kill app",
                "ಆಪ್ ಮುಚ್ಚು", "ऐप बंद करो") ||
            norm == "close" || norm == "exit" || norm == "quit" || norm == "ಮುಚ್ಚು"
        ) {
            return VoiceIntent.CloseCurrentApp
        }
        extractTarget(
            cleaned, norm,
            prefixes = listOf(
                "close ", "exit ", "quit ", "kill ", "force stop ", "shut down ",
                "ಮುಚ್ಚು ", "ಬಂದ್ ಮಾಡು ", "बंद करो ", "మూసివేయి ", "மூடு ", "അടയ്ക്കൂ "
            ),
            suffixes = listOf(" ಮುಚ್ಚು", " ಬಂದ್ ಮಾಡು", " बंद करो", " மூடு", " మూసివేయి", " അടയ്ക്കൂ")
        )?.let { target ->
            val low = target.lowercase(Locale.getDefault())
            if (low == "dock" || low == "bubble") return VoiceIntent.DisableDock
            if (low == "all" || low == "all apps") return VoiceIntent.CloseAllApps
            if (low == "app" || low == "this app" || low == "current app") return VoiceIntent.CloseCurrentApp
            if (low == "call") return VoiceIntent.EndCall
            return VoiceIntent.CloseApp(target)
        }

        if (hasAny(norm, "stop scroll", "stop scrolling", "stop macro", "stop all", "stop speaking", "be quiet", "cancel",
                "ನಿಲ್ಲಿಸು", "ನಿಲ್ಸು", "रोको", "रुक जाओ", "நிறுத்து", "ఆపు", "നിർത്തൂ") ||
            norm == "stop" || hasWord(norm, "stop")
        ) {
            return VoiceIntent.HaltAll
        }

        if (hasAny(norm, "draw", "sketch", "ಚಿತ್ರ ಬಿಡಿಸು", "ಬಿಡಿಸು", "ड्रॉ", "चित्र", "வரை", "గీయి", "വരയ്ക്കൂ")) {
            val shape = DrawableShape.fromText(norm) ?: DrawableShape.HEART
            return VoiceIntent.DrawShape(shape)
        }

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

        extractTarget(
            cleaned, norm,
            prefixes = listOf("install ", "download ", "get app ", "ಇನ್‌ಸ್ಟಾಲ್ ", "ಡೌನ್‌ಲೋಡ್ ", "इंस्टॉल ", "डाउनलोड "),
            suffixes = listOf(" ಇನ್‌ಸ್ಟಾಲ್ ಮಾಡು", " ಡೌನ್‌ಲೋಡ್ ಮಾಡು", " इंस्टॉल करो", " डाउनलोड करो")
        )?.let { return VoiceIntent.InstallApp(it) }

        if (hasAny(norm, "unknown apps", "unknown sources", "install permission", "sideload setting")) {
            return VoiceIntent.OpenUnknownSourcesSettings
        }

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

        extractTarget(
            cleaned, norm,
            prefixes = listOf("open website ", "go to website ", "browse to ", "open site ", "go to "),
            suffixes = emptyList()
        )?.let { return VoiceIntent.OpenWebsite(it) }

        val domainPattern = Regex("^(?:open|visit|launch)\\s+([a-z0-9-]+\\.[a-z]{2,}(?:/\\S*)?)$", RegexOption.IGNORE_CASE)
        domainPattern.find(cleaned)?.let { m ->
            return VoiceIntent.OpenWebsite(m.groupValues[1])
        }

        if (hasAny(norm, "read screen", "what is on screen", "what's on screen", "read text", "read page",
                "ಸ್ಕ್ರೀನ್ ಓದು", "ಓದು", "स्क्रीन पढ़ो", "पढ़ो", "படித்து", "படி", "చదువు", "വായിക്കൂ") ||
            hasWord(norm, "read")
        ) {
            return VoiceIntent.ReadScreen
        }

        if (hasAny(norm, "auto scroll", "start scrolling", "keep scrolling", "scroll loop",
                "ಆಟೋ ಸ್ಕ್ರೋಲ್", "ऑटो स्क्रॉल", "தானியங்கி")) {
            return VoiceIntent.BeginAutoScroll
        }

        if (hasAny(norm, "hide dock", "close dock", "hide bubble", "ಡಾಕ್ ಮುಚ್ಚು", "डॉक बंद")) {
            return VoiceIntent.DisableDock
        }
        if (hasAny(norm, "show dock", "open dock", "launch dock", "show bubble", "ಡಾಕ್ ತೆರೆ", "डॉक खोलो")) {
            return VoiceIntent.EnableDock
        }

        if (hasAny(norm, "open last app", "reopen app", "last opened app")) {
            return VoiceIntent.OpenLastApp
        }

        extractTarget(
            cleaned, norm,
            prefixes = listOf("open ", "launch ", "start app ", "ತೆರೆ ", "ಖೋಲ್ ", "खोलो ", "चालू करो ", "திற ", "తెరువు ", "തുറക്കൂ "),
            suffixes = listOf(" ತೆರೆ", " ತೆರೆಯಿರಿ", " ಓಪನ್ ಮಾಡು", " खोलो", " खोलिए", " ओपन करो", " திற", " திறக்கவும்", " తెరువు", " തുറക്കൂ")
        )?.let { return VoiceIntent.OpenApp(it) }

        extractTarget(
            cleaned, norm,
            prefixes = listOf("click on ", "tap on ", "click ", "tap ", "press ", "ಕ್ಲಿಕ್ ", "ಒತ್ತು ", "क्लिक करो ", "दबाओ ", "தட்டு ", "క్లిక్ ", "ക്ലിക്ക് "),
            suffixes = listOf(" ಕ್ಲಿಕ್ ಮಾಡು", " ಒತ್ತು", " पर क्लिक करो", " दबाओ", " क्लिक करो", " அழுத்து", " నొక్కు", " അമർത്തൂ")
        )?.let { target ->
            val low = target.lowercase(Locale.getDefault())
            if (low == "enter" || low == "send" || low == "submit") return VoiceIntent.PressEnter
            return VoiceIntent.ClickLabel(target)
        }

        extractTarget(
            cleaned, norm,
            prefixes = listOf("type ", "write ", "enter text ", "ಟೈಪ್ ", "ಬರೆ ", "टाइप करो ", "लिखो ", "தட்டச்சு ", "టైప్ ", "ടൈപ്പ് "),
            suffixes = listOf(" ಟೈಪ್ ಮಾಡು", " ಬರೆ", " टाइप करो", " लिखो")
        )?.let { return VoiceIntent.TypeText(it) }

        if (hasAny(norm, "press enter", "hit enter", "send message", "ಕಳಿಸು", "भेजो", "அனுப்பு", "పంపు", "അയക്കൂ") ||
            hasWord(norm, "send")
        ) {
            return VoiceIntent.PressEnter
        }

        val macroQuery = norm.removePrefix("run ").removePrefix("start ").trim()
        macros.firstOrNull { m ->
            val key = m.name.lowercase(Locale.getDefault())
            macroQuery == key || (key.length >= 3 && norm.contains(key))
        }?.let { return VoiceIntent.RunMacro(it) }

        val actionMap: List<Pair<List<String>, MacroAction>> = listOf(
            listOf("screenshot", "screen shot", "capture", "ಸ್ಕ್ರೀನ್ ಶಾಟ್", "स्क्रीनशॉट", "ஸ்கிரீன்ஷாட்", "స్క్రీన్ షాట్", "സ്ക്രീൻഷോട്ട്") to MacroAction.SCREENSHOT,
            listOf("quick settings", "control panel", "ಕ್ವಿಕ್ ಸೆಟ್ಟಿಂಗ್ಸ್", "क्विक सेटिंग्स") to MacroAction.QUICK_SETTINGS,
            listOf("notification", "notifications", "shade", "ನೋಟಿಫಿಕೇಶನ್", "नोटिफिकेशन", "அறிவிப்பு", "నోటిఫికేషన్") to MacroAction.NOTIFICATIONS,
            listOf("lock screen", "lock phone", "sleep", "lock", "ಲಾಕ್", "लॉक", "பூட்டு", "లాక్", "ലോക്ക്") to MacroAction.LOCK_SCREEN,
            listOf("power menu", "restart", "power", "ಪವರ್", "पावर") to MacroAction.POWER_DIALOG,
            listOf("split screen", "split view", "split", "ಸ್ಪ್ಲಿಟ್", "स्प्लिट") to MacroAction.SPLIT_SCREEN,
            listOf("all apps", "app drawer", "ಎಲ್ಲಾ ಆಪ್", "सभी ऐप") to MacroAction.ALL_APPS,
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
            if (keys.any { key -> if (isShortAscii(key)) hasWord(norm, key) else norm.contains(key) }) {
                return VoiceIntent.RunAction(action)
            }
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
                val rest = original.substring(p.length).trim().trimEnd('.', '!', '?')
                if (rest.isNotEmpty()) return rest
            }
        }
        for (s in suffixes) {
            if (lower.endsWith(s)) {
                val rest = original.substring(0, (original.length - s.length).coerceAtLeast(0)).trim().trimEnd('.', '!', '?')
                if (rest.isNotEmpty()) return rest
            }
        }
        return null
    }

    private fun hasAny(value: String, vararg terms: String): Boolean =
        terms.any { value.contains(it) }

    private fun isShortAscii(term: String): Boolean =
        term.length <= 5 && term.all { it.code < 128 }

    private fun hasWord(text: String, word: String): Boolean =
        Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
}
