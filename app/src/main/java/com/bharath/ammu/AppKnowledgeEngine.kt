package com.bharath.ammu

import android.content.Context
import java.util.Locale

data class AppKnowledgeProfile(
    val packageHints: List<String>,
    val displayName: String,
    val quickTips: String,
    val searchLabels: List<String>,
    val synonymMap: Map<String, List<String>>
)

/**
 * Local zero-token, zero-API-key app intelligence engine.
 * - Knows common controls & search fields across popular Android apps.
 * - Inspects the live Accessibility screen tree on ANY app so Jarvis can
 *   see what is on the current page, explain what you can do, and smart-tap
 *   visible buttons, tabs, chats, videos, or controls by natural speech.
 */
class AppKnowledgeEngine(
    private val context: Context,
    private val screenReader: ScreenTreeReader
) {

    private val profiles: List<AppKnowledgeProfile> = listOf(
        AppKnowledgeProfile(
            packageHints = listOf("youtube"),
            displayName = "YouTube",
            quickTips = "search videos, scroll, open Shorts, Subscriptions, Home, skip ad, like, or tap any video",
            searchLabels = listOf("search youtube", "search"),
            synonymMap = mapOf(
                "shorts" to listOf("shorts"),
                "subscriptions" to listOf("subscriptions", "subs"),
                "library" to listOf("you", "library"),
                "pause" to listOf("pause video", "pause"),
                "play" to listOf("play video", "play"),
                "skip ad" to listOf("skip ad", "skip"),
                "skip" to listOf("skip ad", "skip"),
                "like" to listOf("like this video", "like"),
                "subscribe" to listOf("subscribe"),
                "comments" to listOf("comments", "comment"),
                "share" to listOf("share"),
                "next" to listOf("next video", "next"),
                "full screen" to listOf("enter fullscreen", "fullscreen"),
                "home" to listOf("home")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("whatsapp"),
            displayName = "WhatsApp",
            quickTips = "search chats, open any contact, say type then your message, send, or switch to Updates and Calls",
            searchLabels = listOf("ask meta ai or search", "search whatsapp", "search"),
            synonymMap = mapOf(
                "chats" to listOf("chats"),
                "updates" to listOf("updates", "status"),
                "status" to listOf("updates", "status"),
                "calls" to listOf("calls"),
                "communities" to listOf("communities"),
                "send" to listOf("send"),
                "attach" to listOf("attach"),
                "camera" to listOf("camera"),
                "new chat" to listOf("new chat", "send message"),
                "voice call" to listOf("voice call", "call"),
                "video call" to listOf("video call")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("instagram"),
            displayName = "Instagram",
            quickTips = "scroll Reels, like, comment, share, search, or open Home, Profile, and Messages",
            searchLabels = listOf("search and explore", "search"),
            synonymMap = mapOf(
                "reels" to listOf("reels"),
                "search" to listOf("search and explore", "search"),
                "profile" to listOf("profile"),
                "messages" to listOf("message", "messages", "direct"),
                "dm" to listOf("message", "messages", "direct"),
                "like" to listOf("like"),
                "comment" to listOf("comment"),
                "share" to listOf("send post", "share"),
                "home" to listOf("home")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("chrome", "browser", "firefox", "brave", "edge"),
            displayName = "Browser",
            quickTips = "search the web, scroll up or down, open tabs, refresh, or tap any link on screen",
            searchLabels = listOf("search or type web address", "search or type url", "address", "search"),
            synonymMap = mapOf(
                "new tab" to listOf("new tab"),
                "tabs" to listOf("switch or close tabs", "tabs"),
                "refresh" to listOf("reload", "refresh"),
                "reload" to listOf("reload", "refresh"),
                "bookmark" to listOf("bookmark", "add to bookmarks"),
                "menu" to listOf("more options", "menu")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("vending", "play"),
            displayName = "Play Store",
            quickTips = "search apps, tap Install, Open, Update, or scroll results",
            searchLabels = listOf("search apps", "search google play", "search"),
            synonymMap = mapOf(
                "install" to listOf("install"),
                "update" to listOf("update"),
                "open" to listOf("open"),
                "uninstall" to listOf("uninstall")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("maps"),
            displayName = "Google Maps",
            quickTips = "search places, tap Directions, Start, Call, or scroll map details",
            searchLabels = listOf("search here", "search"),
            synonymMap = mapOf(
                "directions" to listOf("directions"),
                "start" to listOf("start"),
                "save" to listOf("save"),
                "call" to listOf("call")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("settings"),
            displayName = "Settings",
            quickTips = "search settings, or say Wi-Fi, Bluetooth, Display, Battery, Sound, or Apps",
            searchLabels = listOf("search settings", "search"),
            synonymMap = mapOf(
                "wifi" to listOf("wi-fi", "internet", "network"),
                "wi-fi" to listOf("wi-fi", "internet", "network"),
                "bluetooth" to listOf("bluetooth", "connected devices"),
                "display" to listOf("display"),
                "battery" to listOf("battery"),
                "sound" to listOf("sound", "volume"),
                "apps" to listOf("apps"),
                "accessibility" to listOf("accessibility")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("gm", "gmail", "email"),
            displayName = "Gmail",
            quickTips = "search emails, compose, reply, archive, or tap any email to open",
            searchLabels = listOf("search in mail", "search"),
            synonymMap = mapOf(
                "compose" to listOf("compose"),
                "reply" to listOf("reply"),
                "send" to listOf("send"),
                "archive" to listOf("archive"),
                "delete" to listOf("delete")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("spotify", "music", "wynk", "jiosaavn"),
            displayName = "Music",
            quickTips = "search songs, play, pause, next track, previous track, or like",
            searchLabels = listOf("what do you want to listen to", "search"),
            synonymMap = mapOf(
                "play" to listOf("play"),
                "pause" to listOf("pause"),
                "next" to listOf("next", "skip"),
                "previous" to listOf("previous"),
                "like" to listOf("like", "heart", "add to")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("dialer", "phone", "contacts", "telecom"),
            displayName = "Phone",
            quickTips = "call any contact by name, read call log, open Recents, or tap Contacts",
            searchLabels = listOf("search contacts", "search"),
            synonymMap = mapOf(
                "recents" to listOf("recents", "recent"),
                "contacts" to listOf("contacts"),
                "favorites" to listOf("favorites", "favourites"),
                "keypad" to listOf("keypad", "dialpad")
            )
        ),
        AppKnowledgeProfile(
            packageHints = listOf("telegram"),
            displayName = "Telegram",
            quickTips = "search chats, open a group, type and send messages, or scroll",
            searchLabels = listOf("search"),
            synonymMap = mapOf(
                "send" to listOf("send"),
                "menu" to listOf("open navigation menu", "menu")
            )
        )
    )

    fun findProfile(packageName: String?): AppKnowledgeProfile? {
        if (packageName.isNullOrBlank()) return null
        val low = packageName.lowercase(Locale.getDefault())
        return profiles.firstOrNull { profile ->
            profile.packageHints.any { low.contains(it) }
        }
    }

    fun getAppDisplayName(packageName: String?): String {
        findProfile(packageName)?.let { return it.displayName }
        if (packageName.isNullOrBlank()) return "this app"
        return runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrElse {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    fun getSearchCandidates(packageName: String?): List<String> {
        val list = mutableListOf<String>()
        findProfile(packageName)?.let { list.addAll(it.searchLabels) }
        list.addAll(listOf("search", "find"))
        return list.distinct()
    }

    /** Short spoken intro right after opening an app so Jarvis uses that app's knowledge. */
    fun buildAppIntro(label: String, packageName: String?): String {
        val profile = findProfile(packageName)
        if (profile != null) {
            return "$label open. You can ${profile.quickTips}."
        }
        val buttons = getVisibleActionLabels(maxItems = 5)
        return if (buttons.isNotEmpty()) {
            "$label open. I see ${buttons.joinToString(", ")}. Tell me what to do."
        } else {
            "$label open. Tell me what to search, scroll, or tap."
        }
    }

    /** Reads the current page deeply: app name + key text + available clickable controls. */
    fun describeCurrentPage(packageName: String?): String {
        val appName = getAppDisplayName(packageName)
        val items = screenReader.readVisibleItems()
        if (items.isEmpty()) {
            return "You are on $appName, but I cannot read any visible text right now."
        }

        val actions = items
            .filter { it.clickable && it.text.trim().length in 2..32 && it.text.trim() != "[password]" }
            .map { it.text.replace("\n", " ").trim() }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .take(7)

        val headings = items
            .filter { !it.clickable && it.text.trim().length in 3..45 && it.text.trim() != "[password]" }
            .map { it.text.replace("\n", " ").trim() }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .take(4)

        val hasSearch = items.any { it.text.lowercase(Locale.getDefault()).contains("search") }
        val hasInput = items.any { it.editable }

        val parts = mutableListOf<String>()
        parts += "You are in $appName."
        if (headings.isNotEmpty()) {
            parts += "On screen: ${headings.joinToString(", ")}."
        }
        if (actions.isNotEmpty()) {
            parts += "You can tap: ${actions.joinToString(", ")}."
        }
        when {
            hasInput -> parts += "There is a text box ready for typing or search."
            hasSearch -> parts += "You can also say search followed by what you want."
        }
        return parts.joinToString(" ")
    }

    /**
     * Resolves a natural spoken phrase against app-specific synonyms AND live
     * on-screen buttons/labels so Jarvis can control almost any page naturally.
     */
    fun resolveBestScreenTarget(spoken: String, packageName: String?): ScreenNodeItem? {
        val clean = spoken.lowercase(Locale.getDefault())
            .replace(Regex("[,.!?;:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.length < 2) return null

        // 1. Check app-specific synonym table first
        val profile = findProfile(packageName)
        if (profile != null) {
            for ((phrase, labels) in profile.synonymMap) {
                if (clean == phrase || clean.contains(phrase)) {
                    for (lbl in labels) {
                        screenReader.findBestClickable(lbl)?.let { return it }
                    }
                }
            }
        }

        // 2. Direct lookup against the live screen tree
        screenReader.findBestClickable(clean)?.let { return it }

        // 3. Drop polite filler words like "please", "the", "button", "option", "open"
        val stripped = clean
            .replace(Regex("\\b(please|the|button|option|tab|icon|click|tap|press|open|go to|show|view)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (stripped.length >= 2 && stripped != clean) {
            screenReader.findBestClickable(stripped)?.let { return it }
        }

        // 4. Token-overlap fallback against clickable items on screen
        val spokenWords = stripped.split(" ").filter { it.length >= 3 }.toSet()
        if (spokenWords.isNotEmpty()) {
            val items = screenReader.readVisibleItems().filter { it.clickable || it.text.length in 3..60 }
            val best = items.maxByOrNull { item ->
                val itemLow = item.text.lowercase(Locale.getDefault())
                spokenWords.count { w -> itemLow.contains(w) }
            }
            if (best != null) {
                val hits = spokenWords.count { w -> best.text.lowercase(Locale.getDefault()).contains(w) }
                if (hits >= 1 && (hits.toFloat() / spokenWords.size) >= 0.5f) {
                    return best
                }
            }
        }
        return null
    }

    private fun getVisibleActionLabels(maxItems: Int): List<String> {
        return screenReader.readVisibleItems()
            .filter { it.clickable && it.text.trim().length in 2..24 && it.text.trim() != "[password]" }
            .map { it.text.replace("\n", " ").trim() }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .take(maxItems)
    }
}
