package com.bharath.ammu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.media.AudioManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class HandsFreeVoiceService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_STOP = "com.bharath.ammu.ACTION_STOP_HANDS_FREE"
        private const val CHANNEL_ID = "ammu_hands_free_voice"
        private const val NOTIF_ID = 4202
        private const val ACTIVE_WINDOW_MS = 8000L
        private const val APP_CONTROL_WINDOW_MS = 15000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: ControlPrefs
    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var useApiLanguageDetection = true
    private var armedUntilMs = 0L
    private var activeAppLabel: String? = null
    private var lastHandledText = ""
    private var lastHandledAtMs = 0L
    private var peakRmsDb = -20f
    private lateinit var audioManager: AudioManager
    private val mutedStreams = mutableSetOf<Int>()
    private val unmuteRunnable = Runnable { unmuteChimeStreams() }

    private val allWakeWords: List<String> by lazy {
        IndianLanguage.entries
            .flatMap { it.wakeWords }
            .map { it.lowercase(Locale.getDefault()) }
            .distinct()
            .sortedByDescending { it.length }
    }

    private val restartRunnable = Runnable {
        if (isRunning) startListeningOnce()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ControlPrefs(this)
        audioManager = getSystemService(AudioManager::class.java)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition not available on this phone", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildNotification("Listening for \"Jarvis\"...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        isRunning = true
        if (recognizer == null) {
            initRecognizer()
        }
        scheduleRestart(300L)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(restartRunnable)
        handler.removeCallbacks(unmuteRunnable)
        unmuteChimeStreams()
        isListening = false
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun initRecognizer() {
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    peakRmsDb = -20f
                }

                override fun onBeginningOfSpeech() {
                    peakRmsDb = -20f
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (rmsdB > peakRmsDb) peakRmsDb = rmsdB
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    if (!isRunning) return
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            Toast.makeText(this@HandsFreeVoiceService, "Allow Microphone permission for Jarvis", Toast.LENGTH_SHORT).show()
                            stopSelf()
                        }
                        12, 13 -> { // ERROR_LANGUAGE_NOT_SUPPORTED / ERROR_LANGUAGE_UNAVAILABLE
                            useApiLanguageDetection = false
                            recreateRecognizer()
                            scheduleRestart(600L)
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            if (audioManager.isMusicActive && System.currentTimeMillis() > armedUntilMs) {
                                scheduleRestart(1500L)
                            } else {
                                muteChimeTemporarily(450L)
                                scheduleRestart(750L)
                            }
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            recreateRecognizer()
                            scheduleRestart(1500L)
                        }
                        else -> scheduleRestart(1000L)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val stillSpeaking = System.currentTimeMillis() <= (QuickControlService.speakingUntilMs + 300L)
                    if (matches.isNotEmpty() && !stillSpeaking) {
                        val now = System.currentTimeMillis()
                        val isArmed = now <= armedUntilMs
                        // STRICT WAKE-WORD GATE: ignore all unrelated voices/sounds completely
                        val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        val topScore = scores?.firstOrNull() ?: 1.0f
                        val isNearVoice = peakRmsDb >= prefs.noiseGateRmsDb || peakRmsDb == -20f
                        val wakeCandidate = matches.firstOrNull { findWakeMatch(it) != null }
                        val topRaw = matches.firstOrNull().orEmpty().trim()
                        val fillerWords = setOf(
                            "uh", "um", "ah", "eh", "oh", "hm", "hmm", "ha", "huh",
                            "yeah", "yep", "no", "mm", "mhm", "the", "a", "an", "and"
                        )
                        val isFillerOnly = topRaw.lowercase(Locale.getDefault()) in fillerWords
                        val chosen = when {
                            wakeCandidate != null -> wakeCandidate.trim()
                            isArmed && isNearVoice && topScore >= (prefs.minConfidencePct / 100f) && !isFillerOnly -> topRaw
                            else -> ""
                        }
                        if (chosen.isNotEmpty()) {
                            val apiDetected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                results?.getString(SpeechRecognizer.DETECTED_LANGUAGE)
                            } else null
                            val detected = if (!apiDetected.isNullOrBlank()) {
                                IndianLanguage.fromTag(apiDetected)
                            } else {
                                IndianLanguage.detectFromText(chosen)
                            }
                            if (detected != null && detected != prefs.voiceLanguage) {
                                prefs.voiceLanguage = detected
                            }
                            processSpokenPhrase(chosen)
                        }
                    }
                    val nextDelay = if (audioManager.isMusicActive && System.currentTimeMillis() > armedUntilMs) 1500L else 650L
                    scheduleRestart(nextDelay)
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }

    private fun recreateRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        if (isRunning) initRecognizer()
    }

    private fun muteChimeTemporarily(durationMs: Long) {
        // Never mute/unmute streams while video or music is playing (prevents audio ducking/pauses)
        if (audioManager.isMusicActive) return
        handler.removeCallbacks(unmuteRunnable)
        val streams = buildList {
            add(AudioManager.STREAM_NOTIFICATION)
            add(AudioManager.STREAM_SYSTEM)
            // Only mute STREAM_MUSIC briefly when no music/video is actively playing
            if (!audioManager.isMusicActive) {
                add(AudioManager.STREAM_MUSIC)
            }
        }
        for (stream in streams) {
            if (stream !in mutedStreams) {
                val ok = runCatching {
                    if (!audioManager.isStreamMute(stream)) {
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
                if (ok) mutedStreams.add(stream)
            }
        }
        handler.postDelayed(unmuteRunnable, durationMs)
    }

    private fun unmuteChimeStreams() {
        val toRestore = mutedStreams.toList()
        mutedStreams.clear()
        for (stream in toRestore) {
            runCatching {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        if (isRunning) handler.postDelayed(restartRunnable, delayMs)
    }

    private fun startListeningOnce() {
        if (!isRunning || isListening) return
        val speakRemaining = (QuickControlService.speakingUntilMs + 600L) - System.currentTimeMillis()
        if (speakRemaining > 0L) {
            scheduleRestart(speakRemaining.coerceAtLeast(350L))
            return
        }
        // Do NOT start SpeechRecognizer while video/music is playing and Jarvis is idle.
        // Android's SpeechRecognizer steals audio focus and mutes/pauses video sound on every cycle.
        if (audioManager.isMusicActive && System.currentTimeMillis() > armedUntilMs) {
            unmuteChimeStreams()
            scheduleRestart(1500L)
            return
        }
        val rec = recognizer ?: run {
            initRecognizer()
            recognizer ?: return
        }
        val lang = prefs.voiceLanguage
        // Silence the repeating Android SpeechRecognizer start/stop chime while idle
        if (System.currentTimeMillis() > armedUntilMs) {
            muteChimeTemporarily(650L)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            if (useApiLanguageDetection && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    ArrayList(IndianLanguage.entries.map { it.bcp47 })
                )
            }
        }
        runCatching { rec.startListening(intent) }.onFailure {
            isListening = false
            recreateRecognizer()
            scheduleRestart(1200L)
        }
    }

    private data class WakeMatch(val token: String, val afterText: String)

    private fun isFuzzyJarvis(word: String): Boolean {
        if (word.length !in 5..8) return false
        val first = word[0]
        if (first !in "jcgsdyz") return false
        if (word.any { it !in 'a'..'z' }) return false
        val dist = levenshtein(word, "jarvis")
        if (dist > 2) return false
        return word.contains("ar") || word.contains("rv") || word.contains("vi") ||
            word.contains("is") || word.contains("as") || word.contains("es")
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.length][b.length]
    }

    private fun findWakeMatch(raw: String): WakeMatch? {
        val norm = raw.lowercase(Locale.getDefault())
            .replace(Regex("[,.!?;:\"'’]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (norm.isEmpty()) return null

        // 1. Exact wake words & multi-word phonetic/native-script phrases
        for (wake in allWakeWords) {
            val idx = when {
                norm == wake -> 0
                norm.startsWith("$wake ") -> 0
                norm.contains(" $wake ") -> norm.indexOf(" $wake ") + 1
                norm.endsWith(" $wake") -> norm.length - wake.length
                else -> -1
            }
            if (idx >= 0) {
                val after = norm.substring(idx + wake.length).trim()
                return WakeMatch(wake, after)
            }
        }

        // 2. Fuzzy match single Latin words close to "jarvis" (e.g. jarsas, jarwas, jarviz, jervis)
        val words = norm.split(" ")
        for (i in words.indices) {
            val w = words[i]
            if (isFuzzyJarvis(w)) {
                val after = words.drop(i + 1).joinToString(" ").trim()
                return WakeMatch(w, after)
            }
        }
        return null
    }

    private fun processSpokenPhrase(raw: String) {
        val now = System.currentTimeMillis()
        val normForDedup = raw.lowercase(Locale.getDefault()).trim()

        if (normForDedup == lastHandledText && (now - lastHandledAtMs) < 1500L) return
        // Drop self-echoed TTS phrases heard through the phone speaker
        val echoPhrases = listOf(
            "didn't find", "did not find", "on the screen", "on this screen",
            "ready to control", "yes, listening", "yes listening",
            "okay, standing by", "standing by", "you are in ", "you can tap"
        )
        if (echoPhrases.any { normForDedup.contains(it) }) return
        lastHandledText = normForDedup
        lastHandledAtMs = now

        val wakeMatch = findWakeMatch(raw)
        val commandText: String? = when {
            wakeMatch != null -> {
                val after = wakeMatch.afterText.trim()
                if (after.isEmpty()) {
                    armedUntilMs = now + ACTIVE_WINDOW_MS
                    QuickControlService.instance?.speakIfEnabled("Yes, listening")
                    updateNotification("Jarvis is listening...")
                    return
                } else {
                    after
                }
            }
            now <= armedUntilMs -> {
                armedUntilMs = 0L
                raw
            }
            else -> return // Ignore unrelated speech completely
        }

        if (commandText.isNullOrBlank()) return

        val lowCmd = commandText.lowercase(Locale.getDefault()).trim()
        if (lowCmd in setOf("stop listening", "go to sleep", "sleep", "exit control", "stand by", "bye", "bye jarvis", "done")) {
            disarmControl()
            QuickControlService.instance?.speakIfEnabled("Okay, standing by")
            return
        }

        val wasControllingApp = activeAppLabel != null
        updateNotification("Heard: $commandText")
        if (activeAppLabel != null) {
            Toast.makeText(this, "Jarvis: $commandText", Toast.LENGTH_SHORT).show()
        }
        val keepArmed = executeTranscript(commandText)
        if (keepArmed || wasControllingApp) {
            val label = activeAppLabel
            if (label != null) {
                armedUntilMs = System.currentTimeMillis() + APP_CONTROL_WINDOW_MS
            }
        } else {
            armedUntilMs = 0L
        }

        handler.postDelayed({
            if (isRunning) {
                val label = activeAppLabel
                if (label != null && System.currentTimeMillis() <= armedUntilMs) {
                    updateNotification("Controlling $label — speak command...")
                } else if (System.currentTimeMillis() > armedUntilMs) {
                    activeAppLabel = null
                    updateNotification("Listening for \"Jarvis\"...")
                }
            }
        }, 2200L)
    }

    private fun armForAppControl(appLabel: String) {
        activeAppLabel = appLabel
        armedUntilMs = System.currentTimeMillis() + APP_CONTROL_WINDOW_MS
        updateNotification("Controlling $appLabel — speak command...")
    }

    private fun disarmControl() {
        activeAppLabel = null
        armedUntilMs = 0L
        updateNotification("Listening for \"Jarvis\"...")
    }

    private fun executeTranscript(transcript: String): Boolean {
        val chain = VoiceCommandParser.parseChain(transcript, prefs.getMacros())
        val svc = QuickControlService.instance
        val memory = JarvisMemory(this)
        val phone = PhoneController(this)
        val muse = MuseLocalPack(this)
        val device = JarvisDevicePack(this)

        if (chain.size == 1) {
            when (val single = chain.first()) {
                is VoiceIntent.OpenApp -> {
                    val launcher = AppLauncher(this)
                    val app = launcher.findBestMatch(single.appName)
                    if (app != null) {
                        launcher.launch(app)
                        memory.recordLastApp(app.label)
                        armForAppControl(app.label)
                        if (svc != null) {
                            handler.postDelayed({
                                runCatching { recognizer?.cancel() }
                                isListening = false
                                svc.announceAppContext(app.label, app.packageName)
                                scheduleRestart(3200L)
                            }, 1200L)
                        }
                        return true
                    } else {
                        launcher.openPlayStoreSearch(single.appName)
                        svc?.speakIfEnabled("Opening Play Store for ${single.appName}")
                        return false
                    }
                }
                VoiceIntent.OpenLastApp -> {
                    val last = memory.getLastApp()
                    if (last != null) {
                        val app = AppLauncher(this).findBestMatch(last)
                        if (app != null) {
                            AppLauncher(this).launch(app)
                            armForAppControl(app.label)
                            if (svc != null) {
                            handler.postDelayed({
                                runCatching { recognizer?.cancel() }
                                isListening = false
                                svc.announceAppContext(app.label, app.packageName)
                                scheduleRestart(3200L)
                            }, 1200L)
                        }
                            return true
                        }
                    }
                    svc?.speakIfEnabled("No previous app remembered yet")
                    return false
                }
                is VoiceIntent.CallContact -> {
                    val res = phone.callContactOrNumber(single.query)
                    svc?.speakIfEnabled(res.spokenMessage)
                    Toast.makeText(this, res.spokenMessage, Toast.LENGTH_SHORT).show()
                    return false
                }
                is VoiceIntent.CallLast -> {
                    val res = phone.callLast(single.filterType)
                    svc?.speakIfEnabled(res.spokenMessage)
                    Toast.makeText(this, res.spokenMessage, Toast.LENGTH_SHORT).show()
                    return false
                }
                is VoiceIntent.ReadCallLog -> {
                    val res = phone.readCallLogSummary(single.filterType)
                    svc?.speakIfEnabled(res.spokenMessage)
                    Toast.makeText(this, res.spokenMessage, Toast.LENGTH_LONG).show()
                    return false
                }
                VoiceIntent.OpenCallLog -> {
                    val res = phone.openCallLog()
                    svc?.speakIfEnabled(res.spokenMessage)
                    return false
                }
                VoiceIntent.AnswerCall -> {
                    val res = phone.answerCall()
                    svc?.speakIfEnabled(res.spokenMessage)
                    return false
                }
                VoiceIntent.EndCall -> {
                    val res = phone.endCall()
                    svc?.speakIfEnabled(res.spokenMessage)
                    return false
                }
                is VoiceIntent.RememberFact -> {
                    memory.save(single.fact)
                    svc?.speakIfEnabled("Got it. I will remember that.")
                    Toast.makeText(this, "Saved: ${single.fact}", Toast.LENGTH_SHORT).show()
                    return false
                }
                is VoiceIntent.RecallMemory -> {
                    val hits = memory.search(single.query)
                    val msg = if (hits.isEmpty()) "I don't have a memory about ${single.query}"
                    else hits.first().text
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                VoiceIntent.ListMemories -> {
                    val all = memory.getAll()
                    val msg = if (all.isEmpty()) "My memory is empty right now."
                    else "I remember: " + all.take(5).joinToString(". ") { it.text }
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                is VoiceIntent.ForgetMemory -> {
                    val removed = memory.forget(single.query)
                    val msg = if (removed > 0) "Forgot $removed memory item." else "Nothing found matching ${single.query}."
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    return false
                }
                VoiceIntent.ClearMemories -> {
                    memory.clearAll()
                    svc?.speakIfEnabled("Cleared all saved memories.")
                    Toast.makeText(this, "Cleared all memories", Toast.LENGTH_SHORT).show()
                    return false
                }
                VoiceIntent.FlashlightOn -> { svc?.speakIfEnabled(device.setFlashlight(true)); return false }
                VoiceIntent.FlashlightOff -> { svc?.speakIfEnabled(device.setFlashlight(false)); return false }
                VoiceIntent.VolumeUp -> { svc?.speakIfEnabled(device.adjustVolume("up")); return false }
                VoiceIntent.VolumeDown -> { svc?.speakIfEnabled(device.adjustVolume("down")); return false }
                VoiceIntent.VolumeMute -> { svc?.speakIfEnabled(device.adjustVolume("mute")); return false }
                VoiceIntent.VolumeMax -> { svc?.speakIfEnabled(device.adjustVolume("max")); return false }
                VoiceIntent.BatteryStatus -> { val m = device.batteryStatus(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.CurrentTime -> { val m = device.currentTime(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.CurrentDate -> { val m = device.currentDate(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                is VoiceIntent.SetTimerMinutes -> { val m = device.scheduleTimerMinutes(single.minutes, single.label); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.TimeLeftOnTimer -> { val m = device.timeLeftOnTimer(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                is VoiceIntent.SetAlarmClock -> { val m = device.setSystemAlarm(single.hour, single.minute, single.label); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                is VoiceIntent.Calculate -> { val m = device.calculateOrConvert(single.expression); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                is VoiceIntent.LogHabit -> { val m = device.logHabit(single.name); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.ListHabits -> { val m = device.listHabits(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                is VoiceIntent.AddBill -> { val m = device.addBill(single.name, single.amount); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.ListBills -> { val m = device.listBills(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                is VoiceIntent.SetRoutine -> { val m = device.applyRoutine(single.mode); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); return false }
                VoiceIntent.ReadNotifications -> { val m = JarvisNotificationService.buildSummary(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                VoiceIntent.ClearNotifications -> { val m = JarvisNotificationService.clear(); svc?.speakIfEnabled(m); return false }
                VoiceIntent.ReadClipboard -> { val m = device.readClipboard(); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                is VoiceIntent.TranslatePhrase -> { val m = device.translatePhrase(single.phrase, single.lang); svc?.speakIfEnabled(m); Toast.makeText(this, m, Toast.LENGTH_LONG).show(); return false }
                is VoiceIntent.SendDraft -> { val m = device.openQuickSendDraft(single.app, single.contact, single.message); svc?.speakIfEnabled(m); return false }
                is VoiceIntent.LogExpense -> {
                    val msg = muse.logExpense(single.amount, single.note)
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    return false
                }
                VoiceIntent.ShowSpending -> {
                    val msg = muse.spendingSummary()
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                VoiceIntent.ClearExpenses -> {
                    val msg = muse.clearExpenses()
                    svc?.speakIfEnabled(msg)
                    return false
                }
                is VoiceIntent.AddSubscription -> {
                    val msg = muse.addSubscription(single.name, single.amount)
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    return false
                }
                VoiceIntent.ListSubscriptions -> {
                    val msg = muse.subscriptionsSummary()
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                is VoiceIntent.AddReminder -> {
                    val msg = muse.addReminder(single.text)
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    return false
                }
                VoiceIntent.ListReminders -> {
                    val msg = muse.remindersSummary()
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                VoiceIntent.ClearReminders -> {
                    val msg = muse.clearReminders()
                    svc?.speakIfEnabled(msg)
                    return false
                }
                VoiceIntent.DailyBriefing -> {
                    val msg = muse.buildBriefing(memory, phone)
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return false
                }
                is VoiceIntent.ShopOnApp -> {
                    val msg = muse.openCommerceSearch(single.platform, single.query)
                    svc?.speakIfEnabled(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    armForAppControl(single.platform.replaceFirstChar { it.uppercase() })
                    return true
                }
                is VoiceIntent.InstallApp -> {
                    AppLauncher(this).openPlayStoreSearch(single.appName)
                    return false
                }
                is VoiceIntent.OpenWebsite -> {
                    AppLauncher(this).openUrl(single.url)
                    return false
                }
                is VoiceIntent.SearchFDroid -> {
                    AppLauncher(this).openFDroidSearch(single.query)
                    return false
                }
                is VoiceIntent.SearchGitHub -> {
                    AppLauncher(this).openGitHubSearch(single.query)
                    return false
                }
                VoiceIntent.OpenUnknownSourcesSettings -> {
                    AppLauncher(this).openUnknownSourcesSettings()
                    return false
                }
                is VoiceIntent.BuildWebsite -> {
                    val site = SiteBuilderEngine.generateAndSave(this, single.description)
                    SiteBuilderEngine.openInBrowser(this, site.file)
                    svc?.speakIfEnabled("Built your ${site.templateName}")
                    return false
                }
                is VoiceIntent.BuildApp -> {
                    val launcher = AppLauncher(this)
                    val editor = launcher.findCodeEditorApp()
                    if (editor != null) launcher.launch(editor)
                    else launcher.openPlayStoreSearch("Acode code editor")
                    return false
                }
                VoiceIntent.EnableDock -> {
                    ContextCompat.startForegroundService(this, Intent(this, FloatingOverlayService::class.java))
                    return false
                }
                VoiceIntent.DisableDock -> {
                    stopService(Intent(this, FloatingOverlayService::class.java))
                    return false
                }
                else -> Unit
            }
        }

        if (svc == null) {
            Toast.makeText(this, "Enable Accessibility Service first for screen controls", Toast.LENGTH_SHORT).show()
            return false
        }
        val closing = chain.any {
            it is VoiceIntent.CloseApp || it is VoiceIntent.CloseCurrentApp || it is VoiceIntent.CloseAllApps
        }
        if (closing) {
            disarmControl()
        }
        svc.runVoiceChain(chain)
        return !closing && activeAppLabel != null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Jarvis Hands-Free Voice",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps listening for the wake word Jarvis without tapping"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, HandsFreeVoiceService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Jarvis Hands-Free Active")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_close, "Stop", stopIntent)
            .build()
    }
}
