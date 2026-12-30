package com.bharath.ammu

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

class QuickControlService : AccessibilityService() {

    interface ServiceListener {
        fun onServiceStateChanged(connected: Boolean) {}
        fun onLogUpdated(entries: List<ActionLogEntry>) {}
        fun onAutoScrollChanged(running: Boolean) {}
        fun onMacroStateChanged(running: Boolean, status: String) {}
        fun onForegroundAppChanged(packageName: String, activeProfile: AppGestureProfile?) {}
    }

    companion object {
        @Volatile
        var instance: QuickControlService? = null
            private set

        private val listeners = CopyOnWriteArrayList<ServiceListener>()
        private val actionLog = mutableListOf<ActionLogEntry>()
        private const val MAX_LOG_SIZE = 25

        fun addListener(listener: ServiceListener) {
            if (!listeners.contains(listener)) listeners.add(listener)
        }

        fun removeListener(listener: ServiceListener) {
            listeners.remove(listener)
        }

        fun getLogSnapshot(): List<ActionLogEntry> = synchronized(actionLog) {
            actionLog.toList()
        }

        fun clearLog() {
            synchronized(actionLog) { actionLog.clear() }
            val empty = emptyList<ActionLogEntry>()
            listeners.forEach { it.onLogUpdated(empty) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: ControlPrefs
    private lateinit var screenReader: ScreenTreeReader
    private lateinit var textEntry: TextEntry
    private lateinit var drawingEngine: GestureDrawingEngine
    private var speaker: AmmuSpeaker? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    var isAutoScrolling: Boolean = false
        private set

    var isMacroRunning: Boolean = false
        private set

    var currentForegroundPackage: String = ""
        private set

    private var macroRunnable: Runnable? = null

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!isAutoScrolling) return
            swipeUp()
            val delay = activeProfile()?.autoScrollIntervalMs ?: prefs.autoScrollIntervalMs
            handler.postDelayed(this, delay)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = ControlPrefs(this)
        screenReader = ScreenTreeReader(this)
        textEntry = TextEntry(this)
        drawingEngine = GestureDrawingEngine(this)
        speaker = AmmuSpeaker(this)
        instance = this
        recordLog("Service connected", true)
        listeners.forEach { it.onServiceStateChanged(true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotEmpty() && pkg != currentForegroundPackage && pkg != "android" && pkg != "com.android.systemui") {
                currentForegroundPackage = pkg
                val profile = activeProfile()
                listeners.forEach { it.onForegroundAppChanged(pkg, profile) }
            }
        }
    }

    fun activeProfile(): AppGestureProfile? =
        prefs.findActiveProfileForPackage(currentForegroundPackage)

    override fun onInterrupt() {
        stopAutoScroll()
        stopMacro()
    }

    override fun onDestroy() {
        stopAutoScroll()
        stopMacro()
        speaker?.shutdown()
        speaker = null
        instance = null
        recordLog("Service disconnected", false)
        listeners.forEach { it.onServiceStateChanged(false) }
        super.onDestroy()
    }

    fun isUpiBlocked(): Boolean =
        prefs.upiGuardEnabled && UpiSafetyGuard.isProtectedPaymentApp(currentForegroundPackage)

    fun readScreenAloud(): String {
        if (isUpiBlocked()) {
            val msg = "UPI safety guard paused screen reading on this payment app."
            recordLog(msg, false)
            speakIfEnabled(msg)
            return msg
        }
        val summary = screenReader.buildReadableSummary()
        recordLog("Read screen (${summary.length} chars)", true)
        speakIfEnabled(summary)
        return summary
    }

    fun clickButtonByLabel(label: String): Boolean {
        if (isUpiBlocked()) {
            recordLog("Blocked click on UPI app", false)
            return false
        }
        val item = screenReader.findBestClickable(label)
        if (item == null) {
            recordLog("Label not found: $label", false)
            return false
        }
        val clickedNode = screenReader.clickNode(item)
        val ok = if (clickedNode) {
            true
        } else {
            val dm = resources.displayMetrics
            tapNormalized(
                item.bounds.centerX().toFloat() / dm.widthPixels.coerceAtLeast(1),
                item.bounds.centerY().toFloat() / dm.heightPixels.coerceAtLeast(1),
                "Tap [${item.text.take(18)}]"
            )
        }
        triggerHaptic()
        recordLog("Click [${item.text.take(20)}]", ok)
        return ok
    }

    fun typeIntoFocusedField(text: String): Boolean {
        if (isUpiBlocked()) {
            recordLog("Blocked typing on UPI app", false)
            return false
        }
        val ok = textEntry.typeIntoFocused(text)
        triggerHaptic()
        recordLog("Type (${text.take(18)})", ok)
        return ok
    }

    fun pressEnterOrSend(): Boolean {
        if (isUpiBlocked()) {
            recordLog("Blocked Send on UPI app", false)
            return false
        }
        val ok = textEntry.pressEnterOrSend()
        triggerHaptic()
        recordLog("Press Enter/Send", ok)
        return ok
    }

    fun drawShape(shape: DrawableShape, onDone: (Boolean) -> Unit = {}) {
        if (isUpiBlocked()) {
            recordLog("Blocked drawing on UPI app", false)
            onDone(false)
            return
        }
        recordLog("Drawing ${shape.displayName}...", true)
        speakIfEnabled("Drawing ${shape.displayName}")
        drawingEngine.draw(shape) { ok ->
            recordLog("Drew ${shape.displayName}", ok)
            onDone(ok)
        }
    }

    fun runVoiceChain(intents: List<VoiceIntent>) {
        if (intents.isEmpty()) return
        val launcher = AppLauncher(this)
        val queue = ArrayDeque(intents)

        fun stepNext() {
            if (queue.isEmpty()) return
            val cmd = queue.removeFirst()
            var delayMs = 650L

            when (cmd) {
                is VoiceIntent.OpenApp -> {
                    val app = launcher.findBestMatch(cmd.appName)
                    if (app != null) {
                        launcher.launch(app)
                        JarvisMemory(this).recordLastApp(app.label)
                        recordLog("Open ${app.label}", true)
                        speakIfEnabled("Opening ${app.label}")
                        delayMs = 1900L
                    } else {
                        launcher.openPlayStoreSearch(cmd.appName)
                        recordLog("Play Store search: ${cmd.appName}", true)
                        speakIfEnabled("${cmd.appName} is not installed. Opening Play Store.")
                        delayMs = 1800L
                    }
                }
                VoiceIntent.OpenLastApp -> {
                    val last = JarvisMemory(this).getLastApp()
                    val app = last?.let { launcher.findBestMatch(it) }
                    if (app != null) {
                        launcher.launch(app)
                        recordLog("Reopen ${app.label}", true)
                        speakIfEnabled("Opening ${app.label}")
                        delayMs = 1600L
                    } else {
                        speakIfEnabled("No previous app remembered yet")
                    }
                }
                VoiceIntent.CloseCurrentApp -> {
                    closeCurrentApp()
                    delayMs = 1200L
                }
                is VoiceIntent.CloseApp -> {
                    closeAppByName(cmd.appName, launcher)
                    delayMs = 1400L
                }
                VoiceIntent.CloseAllApps -> {
                    closeAllApps()
                    delayMs = 1500L
                }
                is VoiceIntent.CallContact -> {
                    val res = PhoneController(this).callContactOrNumber(cmd.query)
                    recordLog(res.spokenMessage, res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 1200L
                }
                is VoiceIntent.CallLast -> {
                    val res = PhoneController(this).callLast(cmd.filterType)
                    recordLog(res.spokenMessage, res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 1200L
                }
                is VoiceIntent.ReadCallLog -> {
                    val res = PhoneController(this).readCallLogSummary(cmd.filterType)
                    recordLog("Read call log (${cmd.filterType})", res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 1000L
                }
                VoiceIntent.OpenCallLog -> {
                    val res = PhoneController(this).openCallLog()
                    recordLog("Open call list", res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 1200L
                }
                VoiceIntent.AnswerCall -> {
                    val res = PhoneController(this).answerCall()
                    recordLog(res.spokenMessage, res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 800L
                }
                VoiceIntent.EndCall -> {
                    val res = PhoneController(this).endCall()
                    recordLog(res.spokenMessage, res.ok)
                    speakIfEnabled(res.spokenMessage)
                    delayMs = 800L
                }
                is VoiceIntent.RememberFact -> {
                    JarvisMemory(this).save(cmd.fact)
                    recordLog("Remembered: ${cmd.fact.take(24)}", true)
                    speakIfEnabled("Got it. I will remember that.")
                    delayMs = 600L
                }
                is VoiceIntent.RecallMemory -> {
                    val hits = JarvisMemory(this).search(cmd.query)
                    val msg = if (hits.isEmpty()) "I don't have a memory about ${cmd.query}" else hits.first().text
                    recordLog("Recall: ${cmd.query}", hits.isNotEmpty())
                    speakIfEnabled(msg)
                    delayMs = 800L
                }
                VoiceIntent.ListMemories -> {
                    val all = JarvisMemory(this).getAll()
                    val msg = if (all.isEmpty()) "My memory is empty right now."
                    else "I remember: " + all.take(5).joinToString(". ") { it.text }
                    recordLog("List memories (${all.size})", true)
                    speakIfEnabled(msg)
                    delayMs = 1000L
                }
                is VoiceIntent.ForgetMemory -> {
                    val removed = JarvisMemory(this).forget(cmd.query)
                    val msg = if (removed > 0) "Forgot $removed memory item." else "Nothing found matching ${cmd.query}."
                    recordLog(msg, removed > 0)
                    speakIfEnabled(msg)
                    delayMs = 600L
                }
                VoiceIntent.ClearMemories -> {
                    JarvisMemory(this).clearAll()
                    recordLog("Cleared all memories", true)
                    speakIfEnabled("Cleared all saved memories.")
                    delayMs = 600L
                }
                is VoiceIntent.InstallApp -> {
                    launcher.openPlayStoreSearch(cmd.appName)
                    recordLog("Install via Play Store: ${cmd.appName}", true)
                    speakIfEnabled("Opening Play Store for ${cmd.appName}")
                    delayMs = 1800L
                }
                is VoiceIntent.OpenWebsite -> {
                    launcher.openUrl(cmd.url)
                    recordLog("Open website: ${cmd.url}", true)
                    speakIfEnabled("Opening website")
                    delayMs = 1800L
                }
                is VoiceIntent.SearchFDroid -> {
                    launcher.openFDroidSearch(cmd.query)
                    recordLog("F-Droid search: ${cmd.query}", true)
                    speakIfEnabled("Searching F-Droid for ${cmd.query}")
                    delayMs = 1800L
                }
                is VoiceIntent.SearchGitHub -> {
                    launcher.openGitHubSearch(cmd.query)
                    recordLog("GitHub search: ${cmd.query}", true)
                    speakIfEnabled("Searching GitHub for ${cmd.query}")
                    delayMs = 1800L
                }
                VoiceIntent.OpenUnknownSourcesSettings -> {
                    launcher.openUnknownSourcesSettings()
                    recordLog("Open Unknown Apps Settings", true)
                    speakIfEnabled("Opening install unknown apps settings")
                    delayMs = 1200L
                }
                is VoiceIntent.BuildWebsite -> {
                    val site = SiteBuilderEngine.generateAndSave(this, cmd.description)
                    SiteBuilderEngine.openInBrowser(this, site.file)
                    recordLog("Built ${site.templateName}: ${site.file.name}", true)
                    speakIfEnabled("Built your ${site.templateName} and opening it now")
                    delayMs = 1600L
                }
                is VoiceIntent.BuildApp -> {
                    val editor = launcher.findCodeEditorApp()
                    if (editor != null) {
                        launcher.launch(editor)
                        recordLog("Opened ${editor.label} to build ${cmd.description}", true)
                        speakIfEnabled("Opening ${editor.label} to build ${cmd.description}")
                    } else {
                        launcher.openPlayStoreSearch("Acode code editor")
                        recordLog("No code editor found; opening Play Store", true)
                        speakIfEnabled("Opening Play Store to install a code editor")
                    }
                    delayMs = 1800L
                }
                is VoiceIntent.DrawShape -> {
                    drawShape(cmd.shape) {
                        handler.postDelayed({ stepNext() }, 350L)
                    }
                    return
                }
                is VoiceIntent.ClickLabel -> {
                    clickButtonByLabel(cmd.label)
                    delayMs = 700L
                }
                is VoiceIntent.TypeText -> {
                    typeIntoFocusedField(cmd.text)
                    delayMs = 600L
                }
                VoiceIntent.ReadScreen -> {
                    readScreenAloud()
                    delayMs = 800L
                }
                VoiceIntent.PressEnter -> {
                    pressEnterOrSend()
                    delayMs = 600L
                }
                VoiceIntent.BeginAutoScroll -> startAutoScroll()
                VoiceIntent.HaltAll -> {
                    stopAutoScroll()
                    stopMacro()
                    stopSpeaking()
                }
                VoiceIntent.EnableDock -> {
                    androidx.core.content.ContextCompat.startForegroundService(
                        this,
                        android.content.Intent(this, FloatingOverlayService::class.java)
                    )
                }
                VoiceIntent.DisableDock -> {
                    stopService(android.content.Intent(this, FloatingOverlayService::class.java))
                }
                is VoiceIntent.RunMacro -> {
                    runMacro(cmd.macro)
                    return
                }
                is VoiceIntent.RunAction -> {
                    executeAction(cmd.action)
                    delayMs = 550L
                }
                is VoiceIntent.Unmatched -> {
                    recordLog("Unknown voice step: ${cmd.text}", false)
                }
            }

            if (queue.isNotEmpty()) {
                handler.postDelayed({ stepNext() }, delayMs)
            }
        }

        handler.postDelayed({ stepNext() }, 250L)
    }

    fun speakIfEnabled(text: String) {
        if (prefs.speakReplies) {
            speaker?.speak(text, prefs.voiceLanguage)
        }
    }

    fun stopSpeaking() {
        speaker?.stop()
    }

    fun goHome(): Boolean = performLoggedAction("Home", GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performLoggedAction("Back", GLOBAL_ACTION_BACK)
    fun openRecents(): Boolean = performLoggedAction("Recents", GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performLoggedAction("Notifications", GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performLoggedAction("Quick Settings", GLOBAL_ACTION_QUICK_SETTINGS)
    fun openPowerDialog(): Boolean = performLoggedAction("Power Menu", GLOBAL_ACTION_POWER_DIALOG)

    fun closeCurrentApp() {
        recordLog("Closing current app", true)
        speakIfEnabled("Closing app")
        performGlobalAction(GLOBAL_ACTION_RECENTS)
        handler.postDelayed({
            swipeUp()
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
            }, 450L)
        }, 550L)
    }

    fun closeAppByName(appName: String, launcher: AppLauncher) {
        val app = launcher.findBestMatch(appName)
        if (app == null) {
            recordLog("App not found to close: $appName", false)
            speakIfEnabled("I could not find $appName")
            return
        }
        if (currentForegroundPackage.equals(app.packageName, ignoreCase = true)) {
            recordLog("Closing ${app.label}", true)
            speakIfEnabled("Closing ${app.label}")
            performGlobalAction(GLOBAL_ACTION_RECENTS)
            handler.postDelayed({
                swipeUp()
                handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 450L)
            }, 550L)
            return
        }
        runCatching {
            val infoIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", app.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(infoIntent)
            recordLog("Force stopping ${app.label}", true)
            speakIfEnabled("Closing ${app.label}")
            handler.postDelayed({
                val tapped = clickButtonByLabel("Force stop")
                if (tapped) {
                    handler.postDelayed({
                        clickButtonByLabel("OK") || clickButtonByLabel("Force stop")
                        handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 400L)
                    }, 450L)
                }
            }, 900L)
        }.onFailure {
            speakIfEnabled("Could not open settings for ${app.label}")
        }
    }

    fun closeAllApps() {
        reco
