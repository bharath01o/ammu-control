package com.bharath.ammu

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.content.Intent
import android.net.Uri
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

        @Volatile
        var speakingUntilMs: Long = 0L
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
    private lateinit var appKnowledge: AppKnowledgeEngine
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
        appKnowledge = AppKnowledgeEngine(this, screenReader)
        textEntry = TextEntry(this)
        drawingEngine = GestureDrawingEngine(this)
        speaker = AmmuSpeaker(this)
        instance = this
        recordLog("Service connected", true)
        listeners.forEach { it.onServiceStateChanged(true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Privacy-first: no screen text/content is read; only foreground packageName for gesture profiles.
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

    // --- Screen Reader, Label Click & Text Entry ---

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

    fun searchInCurrentApp(query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) return false
        if (isUpiBlocked()) {
            recordLog("Blocked search on UPI app", false)
            return false
        }
        speakIfEnabled("Searching for $clean")

        // If an input box is already visible/focused, type directly
        val alreadyFocused = findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
        if (alreadyFocused != null && alreadyFocused.isEditable) {
            val typed = textEntry.typeIntoFocused(clean)
            handler.postDelayed({
                if (!textEntry.pressEnterOrSend()) {
                    clickButtonByLabel("search")
                }
            }, 300L)
            recordLog("Search ($clean)", typed)
            return typed
        }

        // Otherwise tap the app's search icon/bar first, then type and submit
        val searchCandidates = appKnowledge.getSearchCandidates(currentForegroundPackage)
        var tapped = false
        for (candidate in searchCandidates) {
            if (clickButtonByLabel(candidate)) {
                tapped = true
                break
            }
        }
        if (tapped) {
            handler.postDelayed({
                val typed = textEntry.typeIntoFocused(clean)
                handler.postDelayed({
                    if (!textEntry.pressEnterOrSend()) {
                        clickButtonByLabel("search")
                    }
                }, 320L)
                recordLog("Search ($clean)", typed)
            }, 550L)
            return true
        }

        recordLog("Search box not found", false)
        speakIfEnabled("Could not find a search button on this screen")
        return false
    }

    fun describeCurrentPage(): String {
        if (isUpiBlocked()) {
            val msg = "Payment app protected. I won't read this screen."
            speakIfEnabled(msg)
            return msg
        }
        val summary = appKnowledge.describeCurrentPage(currentForegroundPackage)
        recordLog("Describe Page", true)
        speakIfEnabled(summary)
        android.widget.Toast.makeText(this, summary, android.widget.Toast.LENGTH_LONG).show()
        return summary
    }

    fun announceAppContext(label: String, packageName: String?) {
        val intro = appKnowledge.buildAppIntro(label, packageName ?: currentForegroundPackage)
        recordLog("Context: $label", true)
        speakIfEnabled(intro)
        android.widget.Toast.makeText(this, intro, android.widget.Toast.LENGTH_LONG).show()
    }

    fun trySmartScreenAction(spokenText: String): Boolean {
        if (isUpiBlocked()) return false
        val target = appKnowledge.resolveBestScreenTarget(spokenText, currentForegroundPackage) ?: return false
        val clickedNode = screenReader.clickNode(target)
        val ok = if (clickedNode) {
            true
        } else {
            val dm = resources.displayMetrics
            tapNormalized(
                target.bounds.centerX().toFloat() / dm.widthPixels.coerceAtLeast(1),
                target.bounds.centerY().toFloat() / dm.heightPixels.coerceAtLeast(1),
                "SmartTap [${target.text.take(18)}]"
            )
        }
        triggerHaptic()
        recordLog("SmartTap [${target.text.take(20)}]", ok)
        if (ok) speakIfEnabled("Tapped ${target.text.take(28)}")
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
                VoiceIntent.FlashlightOn -> { speakIfEnabled(JarvisDevicePack(this).setFlashlight(true)); delayMs = 400L }
                VoiceIntent.FlashlightOff -> { speakIfEnabled(JarvisDevicePack(this).setFlashlight(false)); delayMs = 400L }
                VoiceIntent.VolumeUp -> { speakIfEnabled(JarvisDevicePack(this).adjustVolume("up")); delayMs = 400L }
                VoiceIntent.VolumeDown -> { speakIfEnabled(JarvisDevicePack(this).adjustVolume("down")); delayMs = 400L }
                VoiceIntent.VolumeMute -> { speakIfEnabled(JarvisDevicePack(this).adjustVolume("mute")); delayMs = 400L }
                VoiceIntent.VolumeMax -> { speakIfEnabled(JarvisDevicePack(this).adjustVolume("max")); delayMs = 400L }
                VoiceIntent.BatteryStatus -> { speakIfEnabled(JarvisDevicePack(this).batteryStatus()); delayMs = 700L }
                VoiceIntent.CurrentTime -> { speakIfEnabled(JarvisDevicePack(this).currentTime()); delayMs = 700L }
                VoiceIntent.CurrentDate -> { speakIfEnabled(JarvisDevicePack(this).currentDate()); delayMs = 700L }
                is VoiceIntent.SetTimerMinutes -> { speakIfEnabled(JarvisDevicePack(this).scheduleTimerMinutes(cmd.minutes, cmd.label)); delayMs = 800L }
                VoiceIntent.TimeLeftOnTimer -> { speakIfEnabled(JarvisDevicePack(this).timeLeftOnTimer()); delayMs = 700L }
                is VoiceIntent.SetAlarmClock -> { speakIfEnabled(JarvisDevicePack(this).setSystemAlarm(cmd.hour, cmd.minute, cmd.label)); delayMs = 800L }
                is VoiceIntent.Calculate -> { speakIfEnabled(JarvisDevicePack(this).calculateOrConvert(cmd.expression)); delayMs = 800L }
                is VoiceIntent.LogHabit -> { speakIfEnabled(JarvisDevicePack(this).logHabit(cmd.name)); delayMs = 700L }
                VoiceIntent.ListHabits -> { speakIfEnabled(JarvisDevicePack(this).listHabits()); delayMs = 900L }
                is VoiceIntent.AddBill -> { speakIfEnabled(JarvisDevicePack(this).addBill(cmd.name, cmd.amount)); delayMs = 700L }
                VoiceIntent.ListBills -> { speakIfEnabled(JarvisDevicePack(this).listBills()); delayMs = 900L }
                is VoiceIntent.SetRoutine -> { speakIfEnabled(JarvisDevicePack(this).applyRoutine(cmd.mode)); delayMs = 700L }
                VoiceIntent.ReadNotifications -> { speakIfEnabled(JarvisNotificationService.buildSummary()); delayMs = 1000L }
                VoiceIntent.ClearNotifications -> { speakIfEnabled(JarvisNotificationService.clear()); delayMs = 500L }
                VoiceIntent.ReadClipboard -> { speakIfEnabled(JarvisDevicePack(this).readClipboard()); delayMs = 800L }
                is VoiceIntent.TranslatePhrase -> { speakIfEnabled(JarvisDevicePack(this).translatePhrase(cmd.phrase, cmd.lang)); delayMs = 800L }
                is VoiceIntent.SendDraft -> { speakIfEnabled(JarvisDevicePack(this).openQuickSendDraft(cmd.app, cmd.contact, cmd.message)); delayMs = 800L }
                is VoiceIntent.LogExpense -> {
                    val msg = MuseLocalPack(this).logExpense(cmd.amount, cmd.note)
                    recordLog("Expense logged", true)
                    speakIfEnabled(msg)
                    delayMs = 800L
                }
                VoiceIntent.ShowSpending -> {
                    val msg = MuseLocalPack(this).spendingSummary()
                    speakIfEnabled(msg)
                    delayMs = 1000L
                }
                VoiceIntent.ClearExpenses -> {
                    val msg = MuseLocalPack(this).clearExpenses()
                    speakIfEnabled(msg)
                    delayMs = 600L
                }
                is VoiceIntent.AddSubscription -> {
                    val msg = MuseLocalPack(this).addSubscription(cmd.name, cmd.amount)
                    speakIfEnabled(msg)
                    delayMs = 800L
                }
                VoiceIntent.ListSubscriptions -> {
                    val msg = MuseLocalPack(this).subscriptionsSummary()
                    speakIfEnabled(msg)
                    delayMs = 1000L
                }
                is VoiceIntent.AddReminder -> {
                    val msg = MuseLocalPack(this).addReminder(cmd.text)
                    speakIfEnabled(msg)
                    delayMs = 800L
                }
                VoiceIntent.ListReminders -> {
                    val msg = MuseLocalPack(this).remindersSummary()
                    speakIfEnabled(msg)
                    delayMs = 1000L
                }
                VoiceIntent.ClearReminders -> {
                    val msg = MuseLocalPack(this).clearReminders()
                    speakIfEnabled(msg)
                    delayMs = 600L
                }
                VoiceIntent.DailyBriefing -> {
                    val msg = MuseLocalPack(this).buildBriefing(JarvisMemory(this), PhoneController(this))
                    speakIfEnabled(msg)
                    delayMs = 1200L
                }
                is VoiceIntent.ShopOnApp -> {
                    val msg = MuseLocalPack(this).openCommerceSearch(cmd.platform, cmd.query)
                    speakIfEnabled(msg)
                    delayMs = 900L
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
                is VoiceIntent.SearchInApp -> {
                    searchInCurrentApp(cmd.query)
                    delayMs = 1300L
                }
                is VoiceIntent.ClickLabel -> {
                    clickButtonByLabel(cmd.label)
                    delayMs = 700L
                }
                is VoiceIntent.TypeText -> {
                    typeIntoFocusedField(cmd.text)
                    delayMs = 600L
                }
                VoiceIntent.DescribePage -> {
                    describeCurrentPage()
                    delayMs = 1200L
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
                    if (!trySmartScreenAction(cmd.text)) {
                        recordLog("Unmatched: ${cmd.text.take(20)}", false)
                        // Silent on unmatched to prevent TTS-to-mic echo loop
                    }
                    delayMs = 600L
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

    // --- Global System Actions ---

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
            // Swipe up the center card in Recents to dismiss it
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
        // If the app is currently open on screen, dismiss it directly from Recents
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
        // Otherwise open App Info and tap Force Stop -> OK via Accessibility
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
        recordLog("Closing all apps", true)
        speakIfEnabled("Closing all apps")
        performGlobalAction(GLOBAL_ACTION_RECENTS)
        handler.postDelayed({
            val cleared = clickButtonByLabel("Clear all") ||
                clickButtonByLabel("Close all") ||
                clickButtonByLabel("Clear")
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
                if (!cleared) {
                    recordLog("No Clear all button found on Recents", false)
                }
            }, 500L)
        }, 650L)
    }

    fun toggleSplitScreen(): Boolean =
        performLoggedAction("Split Screen", GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performLoggedAction("Lock Screen", GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            recordLog("Lock Screen (requires API 28+)", false)
            false
        }
    }

    fun takeScreenshot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performLoggedAction("Screenshot", GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            recordLog("Screenshot (requires API 28+)", false)
            false
        }
    }

    fun openAllApps(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performLoggedAction("All Apps", GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS)
        } else {
            recordLog("All Apps (requires API 31+)", false)
            false
        }
    }

    private fun performLoggedAction(label: String, actionId: Int): Boolean {
        val ok = performGlobalAction(actionId)
        triggerHaptic()
        recordLog(label, ok)
        return ok
    }

    // --- Precision Gestures ---

    fun swipeUp(): Boolean = directionalSwipe("Swipe Up", vertical = true, forward = true)
    fun swipeDown(): Boolean = directionalSwipe("Swipe Down", vertical = true, forward = false)
    fun swipeLeft(): Boolean = directionalSwipe("Swipe Left", vertical = false, forward = true)
    fun swipeRight(): Boolean = directionalSwipe("Swipe Right", vertical = false, forward = false)

    private fun directionalSwipe(label: String, vertical: Boolean, forward: Boolean): Boolean {
        val profile = activeProfile()
        val durationMs = profile?.swipeDurationMs ?: prefs.swipeDurationMs
        val distPct = profile?.swipeDistancePct ?: prefs.swipeDistancePct
        val dm = resources.displayMetrics
        val distFrac = (distPct / 100f).coerceIn(0.2f, 0.9f)
        val half = distFrac / 2f
        val start = if (forward) 0.5f + half else 0.5f - half
        val end = if (forward) 0.5f - half else 0.5f + half

        val x1 = if (vertical) dm.widthPixels * 0.5f else dm.widthPixels * start
        val y1 = if (vertical) dm.heightPixels * start else dm.heightPixels * 0.5f
        val x2 = if (vertical) dm.widthPixels * 0.5f else dm.widthPixels * end
        val y2 = if (vertical) dm.heightPixels * end else dm.heightPixels * 0.5f

        val tag = if (profile != null) "$label [${profile.appName}]" else label
        return dispatchSwipePx(tag, x1, y1, x2, y2, durationMs)
    }

    fun customNormalizedSwipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val dm = resources.displayMetrics
        return dispatchSwipePx(
            "Custom Swipe",
            x1.coerceIn(0.05f, 0.95f) * dm.widthPixels,
            y1.coerceIn(0.05f, 0.95f) * dm.heightPixels,
            x2.coerceIn(0.05f, 0.95f) * dm.widthPixels,
            y2.coerceIn(0.05f, 0.95f) * dm.heightPixels,
            prefs.swipeDurationMs
        )
    }

    fun tapNormalized(x: Float, y: Float, label: String = "Tap"): Boolean {
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(
                x.coerceIn(0.05f, 0.95f) * dm.widthPixels,
                y.coerceIn(0.05f, 0.95f) * dm.heightPixels
            )
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60L))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        triggerHaptic()
        recordLog(label, ok)
        return ok
    }

    fun doubleTapCenter(): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val cy = dm.heightPixels * 0.5f
        val path = Path().apply { moveTo(cx, cy) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 50L))
            .addStroke(GestureDescription.StrokeDescription(path, 130L, 50L))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        triggerHaptic()
        recordLog("Double Tap Center", ok)
        return ok
    }

    private fun dispatchSwipePx(
        label: String,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 1200L)))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        triggerHaptic()
        recordLog("$label (${durationMs}ms)", ok)
        return ok
    }

    // --- Auto-Scroll Loop ---

    fun toggleAutoScroll(): Boolean {
        return if (isAutoScrolling) {
            stopAutoScroll()
            false
        } else {
            startAutoScroll()
            true
        }
    }

    fun startAutoScroll() {
        if (isAutoScrolling) return
        isAutoScrolling = true
        recordLog("Auto-Scroll started (${prefs.autoScrollIntervalMs}ms)", true)
        listeners.forEach { it.onAutoScrollChanged(true) }
        handler.post(autoScrollRunnable)
    }

    fun stopAutoScroll() {
        if (!isAutoScrolling) return
        isAutoScrolling = false
        handler.removeCallbacks(autoScrollRunnable)
        recordLog("Auto-Scroll stopped", true)
        listeners.forEach { it.onAutoScrollChanged(false) }
    }

    // --- Macro Runner ---

    fun executeAction(action: MacroAction): Boolean = when (action) {
        MacroAction.HOME -> goHome()
        MacroAction.BACK -> goBack()
        MacroAction.RECENTS -> openRecents()
        MacroAction.NOTIFICATIONS -> openNotifications()
        MacroAction.QUICK_SETTINGS -> openQuickSettings()
        MacroAction.LOCK_SCREEN -> lockScreen()
        MacroAction.POWER_DIALOG -> openPowerDialog()
        MacroAction.SCREENSHOT -> takeScreenshot()
        MacroAction.SPLIT_SCREEN -> toggleSplitScreen()
        MacroAction.ALL_APPS -> openAllApps()
        MacroAction.SWIPE_UP -> swipeUp()
        MacroAction.SWIPE_DOWN -> swipeDown()
        MacroAction.SWIPE_LEFT -> swipeLeft()
        MacroAction.SWIPE_RIGHT -> swipeRight()
        MacroAction.DOUBLE_TAP -> doubleTapCenter()
        MacroAction.DELAY -> true
    }

    fun runMacro(macro: ControlMacro) {
        if (macro.steps.isEmpty()) return
        stopMacro()
        stopAutoScroll()
        isMacroRunning = true

        val queue = ArrayDeque<Pair<Int, MacroStep>>()
        repeat(macro.repeatCount.coerceIn(1, 20)) { round ->
            macro.steps.forEach { step -> queue.addLast((round + 1) to step) }
        }
        val totalSteps = queue.size
        var completed = 0

        recordLog("Macro started: ${macro.name}", true)
        listeners.forEach { it.onMacroStateChanged(true, "Running ${macro.name}...") }

        fun next() {
            if (!isMacroRunning || queue.isEmpty()) {
                val finishedNormally = isMacroRunning
                isMacroRunning = false
                macroRunnable = null
                val msg = if (finishedNormally) "Finished ${macro.name}" else "Stopped"
                recordLog(msg, true)
                listeners.forEach { it.onMacroStateChanged(false, msg) }
                return
            }

            val (round, step) = queue.removeFirst()
            completed++
            listeners.forEach {
                it.onMacroStateChanged(
                    true,
                    "${macro.name} • Step $completed/$totalSteps (×$round)"
                )
            }

            if (step.action != MacroAction.DELAY) {
                executeAction(step.action)
            }
            val wait = step.delayMs.coerceIn(80L, 10000L)
            val r = Runnable { next() }
            macroRunnable = r
            handler.postDelayed(r, wait)
        }

        val initial = Runnable { next() }
        macroRunnable = initial
        handler.postDelayed(initial, 200L)
    }

    fun stopMacro() {
        macroRunnable?.let { handler.removeCallbacks(it) }
        macroRunnable = null
        if (isMacroRunning) {
            isMacroRunning = false
            listeners.forEach { it.onMacroStateChanged(false, "Macro stopped") }
            recordLog("Macro stopped", true)
        }
    }

    // --- Utilities ---

    private fun triggerHaptic() {
        if (!prefs.hapticsEnabled) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
            // Ignore haptic failure on devices without vibrator hardware.
        }
    }

    private fun recordLog(label: String, success: Boolean) {
        val entry = ActionLogEntry(
            timestamp = timeFormat.format(Date()),
            label = label,
            success = success
        )
        val snapshot = synchronized(actionLog) {
            actionLog.add(0, entry)
            while (actionLog.size > MAX_LOG_SIZE) {
                actionLog.removeAt(actionLog.lastIndex)
            }
            actionLog.toList()
        }
        handler.post {
            listeners.forEach { it.onLogUpdated(snapshot) }
        }
    }
}
