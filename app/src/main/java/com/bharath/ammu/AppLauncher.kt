package com.bharath.ammu

import android.content.Context
import android.content.Intent
import java.util.Locale

data class InstalledApp(
    val label: String,
    val packageName: String
)

class AppLauncher(private val context: Context) {

    fun listApps(): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    fun findBestMatch(spokenName: String): InstalledApp? {
        val target = spokenName.lowercase(Locale.getDefault()).trim()
        if (target.isEmpty()) return null
        val apps = listApps()

        // 1. Exact label match
        apps.firstOrNull { it.label.lowercase(Locale.getDefault()) == target }?.let { return it }

        // 2. Common Indian / phonetic aliases
        val aliasMap = mapOf(
            "whatsapp" to "whatsapp",
            "व्हाट्सएप" to "whatsapp",
            "ವಾಟ್ಸಾಪ್" to "whatsapp",
            "வாட்ஸ்அப்" to "whatsapp",
            "వాట్సాప్" to "whatsapp",
            "youtube" to "youtube",
            "यूट्यूब" to "youtube",
            "ಯೂಟ್ಯೂಬ್" to "youtube",
            "instagram" to "instagram",
            "insta" to "instagram",
            "इंस्टाग्राम" to "instagram",
            "ಇನ್ಸ್ಟಾಗ್ರಾಮ್" to "instagram",
            "chrome" to "chrome",
            "क्रोम" to "chrome",
            "ಕ್ರೋಮ್" to "chrome",
            "maps" to "maps",
            "google maps" to "maps",
            "camera" to "camera",
            "कैमरा" to "camera",
            "ಕ್ಯಾಮೆರಾ" to "camera",
            "settings" to "settings",
            "सेटिंग्स" to "settings",
            "ಸೆಟ್ಟಿಂಗ್ಸ್" to "settings",
            "phone" to "phone",
            "dialer" to "phone",
            "gmail" to "gmail",
            "telegram" to "telegram",
            "spotify" to "spotify"
        )
        val canonical = aliasMap[target] ?: target

        // 3. Starts-with or contains match on label
        apps.firstOrNull { it.label.lowercase(Locale.getDefault()).startsWith(canonical) }?.let { return it }
        apps.firstOrNull { it.label.lowercase(Locale.getDefault()).contains(canonical) }?.let { return it }

        // 4. Package name fallback
        return apps.firstOrNull { it.packageName.lowercase(Locale.getDefault()).contains(canonical) }
    }

    fun launch(app: InstalledApp): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun findDrawingApp(): InstalledApp? {
        val drawingKeys = listOf("sketch", "ibispaint", "paint", "draw", "infinite painter", "autodesk", "canvas", "notes", "keep")
        val apps = listApps()
        for (k in drawingKeys) {
            apps.firstOrNull {
                it.label.lowercase(Locale.getDefault()).contains(k) ||
                    it.packageName.lowercase(Locale.getDefault()).contains(k)
            }?.let { return it }
        }
        return null
    }

    fun openPlayStoreSearch(query: String): Boolean {
        val encoded = android.net.Uri.encode(query.trim())
        val marketIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=$encoded&c=apps")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/search?q=$encoded&c=apps")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(marketIntent) }.isSuccess ||
            runCatching { context.startActivity(webIntent) }.isSuccess
    }

    fun openUrl(raw: String): Boolean {
        var clean = raw.trim().replace(" ", "")
        if (clean.isEmpty()) return false
        if (!clean.startsWith("http://", ignoreCase = true) &&
            !clean.startsWith("https://", ignoreCase = true)
        ) {
            clean = "https://$clean"
        }
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(clean)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun openFDroidSearch(query: String): Boolean {
        val encoded = android.net.Uri.encode(query.trim())
        return openUrl("https://search.f-droid.org/?q=$encoded&lang=en")
    }

    fun openGitHubSearch(query: String): Boolean {
        val encoded = android.net.Uri.encode(query.trim())
        return openUrl("https://github.com/search?q=$encoded&type=repositories")
    }

    fun openUnknownSourcesSettings(): Boolean {
        val perApp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        } else {
            null
        }
        val fallback = Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return (perApp != null && runCatching { context.startActivity(perApp) }.isSuccess) ||
            runCatching { context.startActivity(fallback) }.isSuccess
    }

    fun findCodeEditorApp(): InstalledApp? {
        val keys = listOf("acode", "spck", "trebedit", "termux", "sketchware", "code studio", "github", "vscode", "editor")
        val apps = listApps()
        for (k in keys) {
            apps.firstOrNull {
                it.label.lowercase(Locale.getDefault()).contains(k) ||
                    it.packageName.lowercase(Locale.getDefault()).contains(k)
            }?.let { return it }
        }
        return null
    }
}
