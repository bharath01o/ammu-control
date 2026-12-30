package com.bharath.ammu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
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
        private const val ACTIVE_WINDOW_MS = 7000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: ControlPrefs
    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var armedUntilMs = 0L
    private var lastHandledText = ""
    private var lastHandledAtMs = 0L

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

        val notif = buildNotification("Listening for \"Ammu\"...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        isRunning = true
        if (recognizer == null) {
            initRecognizer()
        }
        scheduleRestart(250L)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(restartRunnable)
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
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    if (!isRunning) return
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            Toast.makeText(this@HandsFreeVoiceService, "Allow Microphone permission for hands-free", Toast.LENGTH_SHORT).show()
                            stopSelf()
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleRestart(350L)
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            recreateRecognizer()
                            scheduleRestart(1400L)
                        }
                        else -> scheduleRestart(900L)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val heard = matches?.firstOrNull().orEmpty().trim()
                    if (heard.isNotEmpty()) {
                        val apiDetected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            results?.getString(SpeechRecognizer.DETECTED_LANGUAGE)
                        } else null
                        val detected = if (!apiDetected.isNullOrBlank()) {
                            IndianLanguage.fromTag(apiDetected)
                        } else {
                            IndianLanguage.detectFromText(heard)
                        }
                        if (detected != null && detected != prefs.voiceLanguage) {
                            prefs.voiceLanguage = detected
                        }
                        processSpokenPhrase(heard)
                    }
                    scheduleRestart(350L)
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }

    private fun recreateRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
        if (isRunning) initRecognizer()
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        if (isRunning) handler.postDelayed(restartRunnable, delayMs)
    }

    private fun startListeningOnce() {
        if (!isRunning || isListening) return
        val rec = recognizer ?: return
        val lang = prefs.voiceLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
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

    private fun processSpokenPhrase(raw: String) {
        val now = System.currentTimeMillis()
        val low = raw.lowercase(Locale.getDefault()).trim()

        if (low == lastHandledText && (now - lastHandledAtMs) < 1800L) return
        lastHandledText = low
        lastHandledAtMs = now

        val matchedWake = allWakeWords.firstOrNull { wake ->
            low == wake || low.startsWith("$wake ") || low.startsWith("$wake,") || low.contains(" $wake ")
        }

        val commandText: String? = when {
            matchedWake != null -> {
                val idx = low.indexOf(matchedWake)
                val after = raw.substring(idx + matchedWake.length).trim().trimStart(',', ':', '-', ' ')
                if (after.isEmpty()) {
                    armedUntilMs = now + ACTIVE_WINDOW_MS
                    QuickControlService.instance?.speakIfEnabled("Yes, listening")
                    updateNotification("Listening for your command...")
                    return
                } else {
                    after
                }
            }
            now <= armedUntilMs -> {
                armedUntilMs = 0L
                raw
            }
            else -> null
        }

        if (commandText.isNullOrBlank()) return

        armedUntilMs = 0L
        updateNotification("Heard: $commandText")
        executeTranscript(commandText)
        handler.postDelayed({
            if (isRunning && System.currentTimeMillis() > armedUntilMs) {
                updateNotification("Listening for \"Ammu\"...")
            }
        }, 2500L)
    }

    private fun executeTranscript(transcript: String) {
        val chain = VoiceCommandParser.parseChain(transcript, prefs.getMacros())
        val svc = QuickControlService.instance

        if (chain.size == 1) {
            when (val single = chain.first()) {
                is VoiceIntent.OpenApp -> {
                    val launcher = AppLauncher(this)
                    val app = launcher.findBestMatch(single.appName)
                    if (app != null) {
                        launcher.launch(app)
                        svc?.speakIfEnabled("Opening ${app.label}")
                    } else {
                        launcher.openPlayStoreSearch(single.appName)
                        svc?.speakIfEnabled("Opening Play Store for ${single.appName}")
                    }
                    return
                }
                is VoiceIntent.InstallApp -> {
                    AppLauncher(this).openPlayStoreSearch(single.appName)
                    return
                }
                is VoiceIntent.OpenWebsite -> {
                    AppLauncher(this).openUrl(single.url)
                    return
                }
                is VoiceIntent.SearchFDroid -> {
                    AppLauncher(this).openFDroidSearch(single.query)
                    return
                }
                is VoiceIntent.SearchGitHub -> {
                    AppLauncher(this).openGitHubSearch(single.query)
                    return
                }
                VoiceIntent.OpenUnknownSourcesSettings -> {
                    AppLauncher(this).openUnknownSourcesSettings()
                    return
                }
                is VoiceIntent.BuildWebsite -> {
                    val site = SiteBuilderEngine.generateAndSave(this, single.description)
                    SiteBuilderEngine.openInBrowser(this, site.file)
                    svc?.speakIfEnabled("Built your ${site.templateName}")
                    return
                }
                is VoiceIntent.BuildApp -> {
                    val launcher = AppLauncher(this)
                    val editor = launcher.findCodeEditorApp()
                    if (editor != null) {
                        launcher.launch(editor)
                    } else {
                        launcher.openPlayStoreSearch("Acode code editor")
                    }
                    return
                }
                VoiceIntent.EnableDock -> {
                    ContextCompat.startForegroundService(this, Intent(this, FloatingOverlayService::class.java))
                    return
                }
                VoiceIntent.DisableDock -> {
                    stopService(Intent(this, FloatingOverlayService::class.java))
                    return
                }
                else -> Unit
            }
        }

        if (svc == null) {
            Toast.makeText(this, "Enable ammu in Accessibility Settings first", Toast.LENGTH_SHORT).show()
            return
        }
        svc.runVoiceChain(chain)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Ammu Hands-Free Voice",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps listening for the wake word Ammu without tapping"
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
            .setContentTitle("Ammu Hands-Free Active")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_close, "Stop", stopIntent)
            .build()
    }
}
