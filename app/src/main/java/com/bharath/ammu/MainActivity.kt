package com.bharath.ammu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: ControlPrefs
    private lateinit var muse: MuseLocalPack
    private lateinit var memory: JarvisMemory
    private lateinit var phone: PhoneController

    private lateinit var tvOverallBadge: TextView
    private lateinit var tvStatusOutput: TextView
    private lateinit var dotA11y: View
    private lateinit var dotOverlay: View
    private lateinit var dotPerms: View
    private lateinit var dotHandsFree: View
    private lateinit var btnEnableAll: Button
    private lateinit var btnToggleHandsFree: Button
    private lateinit var btnToggleDock: Button

    private var pendingSpecialSetup = false

    private val allRuntimePermissions: Array<String> by lazy {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatus()
        if (pendingSpecialSetup) {
            continueSpecialPermissionsFlow()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = ControlPrefs(this)
        muse = MuseLocalPack(this)
        memory = JarvisMemory(this)
        phone = PhoneController(this)

        tvOverallBadge = findViewById(R.id.tvOverallBadge)
        tvStatusOutput = findViewById(R.id.tvStatusOutput)
        dotA11y = findViewById(R.id.dotA11y)
        dotOverlay = findViewById(R.id.dotOverlay)
        dotPerms = findViewById(R.id.dotPerms)
        dotHandsFree = findViewById(R.id.dotHandsFree)
        btnEnableAll = findViewById(R.id.btnEnableAllPermissions)
        btnToggleHandsFree = findViewById(R.id.btnToggleHandsFree)
        btnToggleDock = findViewById(R.id.btnToggleDock)

        btnEnableAll.setOnClickListener { runOneClickAllPermissions() }
        btnToggleHandsFree.setOnClickListener { toggleHandsFree() }
        btnToggleDock.setOnClickListener { toggleFloatingDock() }
        findViewById<Button>(R.id.btnWakeTuner).setOnClickListener { showWakeTunerDialog() }

        findViewById<Button>(R.id.btnSpeakOnce).setOnClickListener {
            if (!hasMicPermission()) {
                runOneClickAllPermissions()
                return@setOnClickListener
            }
            startActivity(Intent(this, VoiceCommandActivity::class.java))
        }

        findViewById<Button>(R.id.btnBriefing).setOnClickListener {
            val summary = muse.buildBriefing(memory, phone)
            tvStatusOutput.text = summary
            QuickControlService.instance?.speakIfEnabled(summary)
            Toast.makeText(this, summary, Toast.LENGTH_LONG).show()
        }

        val swSpeak = findViewById<Switch>(R.id.swSpeakReplies)
        swSpeak.isChecked = prefs.speakReplies
        swSpeak.setOnCheckedChangeListener { _, checked -> prefs.speakReplies = checked }

        val swUpi = findViewById<Switch>(R.id.swUpiGuard)
        swUpi.isChecked = prefs.upiGuardEnabled
        swUpi.setOnCheckedChangeListener { _, checked -> prefs.upiGuardEnabled = checked }

        bindLanguagePills()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        // If user just returned from granting Overlay, auto-continue to Accessibility
        if (pendingSpecialSetup && hasAllRuntimePermissions()) {
            continueSpecialPermissionsFlow()
        }
    }

    private fun runOneClickAllPermissions() {
        val missingRuntime = allRuntimePermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        pendingSpecialSetup = true
        if (missingRuntime.isNotEmpty()) {
            tvStatusOutput.text = "Allowing Mic, Calls, Contacts, Call Log & Notifications..."
            permissionLauncher.launch(missingRuntime.toTypedArray())
        } else {
            continueSpecialPermissionsFlow()
        }
    }

    private fun continueSpecialPermissionsFlow() {
        if (!Settings.canDrawOverlays(this)) {
            tvStatusOutput.text = "Turn ON 'Display over other apps' for Jarvis, then come back."
            Toast.makeText(this, "Enable Display over other apps", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching { startActivity(intent) }
            return
        }
        if (QuickControlService.instance == null) {
            tvStatusOutput.text = "Turn ON Jarvis / ammu in Accessibility Settings, then come back."
            Toast.makeText(this, "Enable Accessibility Service", Toast.LENGTH_LONG).show()
            runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            return
        }
        pendingSpecialSetup = false
        tvStatusOutput.text = "All permissions enabled! Starting Jarvis..."
        Toast.makeText(this, "All permissions ready!", Toast.LENGTH_SHORT).show()
        if (!HandsFreeVoiceService.isRunning && hasMicPermission()) {
            ContextCompat.startForegroundService(this, Intent(this, HandsFreeVoiceService::class.java))
        }
        refreshStatus()
    }

    private fun toggleHandsFree() {
        if (HandsFreeVoiceService.isRunning) {
            stopService(Intent(this, HandsFreeVoiceService::class.java))
            tvStatusOutput.text = "Jarvis hands-free paused."
        } else {
            if (!hasMicPermission() || QuickControlService.instance == null) {
                runOneClickAllPermissions()
                return
            }
            ContextCompat.startForegroundService(this, Intent(this, HandsFreeVoiceService::class.java))
            tvStatusOutput.text = "Jarvis is listening. Say \"Jarvis\" + command."
        }
        btnToggleHandsFree.postDelayed({ refreshStatus() }, 250L)
    }

    private fun toggleFloatingDock() {
        if (!Settings.canDrawOverlays(this)) {
            runOneClickAllPermissions()
            return
        }
        if (FloatingOverlayService.isRunning) {
            stopService(Intent(this, FloatingOverlayService::class.java))
        } else {
            ContextCompat.startForegroundService(this, Intent(this, FloatingOverlayService::class.java))
        }
        btnToggleDock.postDelayed({ refreshStatus() }, 250L)
    }

    private fun bindLanguagePills() {
        val map = listOf(
            R.id.btnLangEn to IndianLanguage.ENGLISH,
            R.id.btnLangKn to IndianLanguage.KANNADA,
            R.id.btnLangHi to IndianLanguage.HINDI,
            R.id.btnLangTa to IndianLanguage.TAMIL,
            R.id.btnLangTe to IndianLanguage.TELUGU,
            R.id.btnLangMl to IndianLanguage.MALAYALAM
        )
        fun updatePills() {
            val active = prefs.voiceLanguage
            map.forEach { (id, lang) ->
                findViewById<Button>(id).setBackgroundResource(
                    if (lang == active) R.drawable.bg_pill_active else R.drawable.bg_pill_inactive
                )
            }
        }
        map.forEach { (id, lang) ->
            findViewById<Button>(id).setOnClickListener {
                prefs.voiceLanguage = lang
                updatePills()
                Toast.makeText(this, "Language: ${lang.nativeLabel}", Toast.LENGTH_SHORT).show()
            }
        }
        updatePills()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hasAllRuntimePermissions(): Boolean =
        allRuntimePermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun refreshStatus() {
        val a11yOk = QuickControlService.instance != null
        val overlayOk = Settings.canDrawOverlays(this)
        val permsOk = hasAllRuntimePermissions()
        val hfOk = HandsFreeVoiceService.isRunning

        dotA11y.setBackgroundResource(if (a11yOk) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive)
        dotOverlay.setBackgroundResource(if (overlayOk) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive)
        dotPerms.setBackgroundResource(if (permsOk) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive)
        dotHandsFree.setBackgroundResource(if (hfOk) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive)

        val allReady = a11yOk && overlayOk && permsOk
        tvOverallBadge.text = if (allReady) "Ready" else "Setup"
        tvOverallBadge.setBackgroundResource(
            if (allReady) R.drawable.bg_pill_active else R.drawable.bg_pill_inactive
        )
        btnEnableAll.text = if (allReady) "All Permissions Active" else "Enable All Permissions (1 Click)"
        btnEnableAll.isEnabled = !allReady
        btnEnableAll.alpha = if (allReady) 0.7f else 1.0f

        btnToggleHandsFree.text = if (hfOk) "Stop Hands-Free Jarvis" else "Start Hands-Free (\"Jarvis\")"
        btnToggleDock.text = if (FloatingOverlayService.isRunning) "Hide Dock" else "Dock"
    }

    private fun showWakeTunerDialog() {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val tvNoise = TextView(this).apply {
            text = "Noise Gate (RMS): ${String.format("%.1f", prefs.noiseGateRmsDb)} dB"
        }
        val sbNoise = android.widget.SeekBar(this).apply {
            max = 65 // 1.5 .. 8.0 dB
            progress = ((prefs.noiseGateRmsDb - 1.5f) * 10f).toInt().coerceIn(0, 65)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    val db = 1.5f + p / 10f
                    tvNoise.text = "Noise Gate (RMS): ${String.format("%.1f", db)} dB"
                }
                override fun onStartTrackingTouch(s: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(s: android.widget.SeekBar?) = Unit
            })
        }
        val tvConf = TextView(this).apply {
            text = "Voice Confidence Filter: ${prefs.minConfidencePct}%"
            setPadding(0, 24, 0, 0)
        }
        val sbConf = android.widget.SeekBar(this).apply {
            max = 70 // 20 .. 90 %
            progress = (prefs.minConfidencePct - 20).coerceIn(0, 70)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    tvConf.text = "Voice Confidence Filter: ${20 + p}%"
                }
                override fun onStartTrackingTouch(s: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(s: android.widget.SeekBar?) = Unit
            })
        }
        container.addView(tvNoise)
        container.addView(sbNoise)
        container.addView(tvConf)
        container.addView(sbConf)

        android.app.AlertDialog.Builder(this)
            .setTitle("Wake-Word & Noise Tuner")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                prefs.noiseGateRmsDb = 1.5f + sbNoise.progress / 10f
                prefs.minConfidencePct = 20 + sbConf.progress
                tvStatusOutput.text = "Saved Tuner: ${String.format("%.1f", prefs.noiseGateRmsDb)} dB, ${prefs.minConfidencePct}% confidence."
                Toast.makeText(this, "Tuner saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
