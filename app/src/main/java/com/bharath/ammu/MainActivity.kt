package com.bharath.ammu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.bharath.ammu.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity(), QuickControlService.ServiceListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: ControlPrefs

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            startOrStopFloatingDock()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = ControlPrefs(this)
        binding.tvSubtitle.text = "Control Suite v3.3 • Site Builder & Voice • API ${Build.VERSION.SDK_INT}"

        bindHeaderButtons()
        bindSystemControls()
        bindGestureStudio()
        bindPreferences()
        bindVoiceSection()
        bindProfilesSection()
        bindMacroSection()
        bindLogSection()

        renderAppProfiles()
        renderMacros()
        refreshAllStatuses()
        updateLogView(QuickControlService.getLogSnapshot())
    }

    override fun onStart() {
        super.onStart()
        QuickControlService.addListener(this)
        refreshAllStatuses()
    }

    override fun onStop() {
        QuickControlService.removeListener(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refreshAllStatuses()
    }

    // --- Service Callbacks ---

    override fun onServiceStateChanged(connected: Boolean) {
        runOnUiThread { refreshServiceBadge(connected) }
    }

    override fun onLogUpdated(entries: List<ActionLogEntry>) {
        runOnUiThread { updateLogView(entries) }
    }

    override fun onAutoScrollChanged(running: Boolean) {
        runOnUiThread { updateAutoScrollButton(running) }
    }

    override fun onMacroStateChanged(running: Boolean, status: String) {
        runOnUiThread {
            binding.macroStatusBar.visibility = if (running) View.VISIBLE else View.GONE
            binding.tvMacroStatus.text = status
        }
    }

    override fun onForegroundAppChanged(packageName: String, activeProfile: AppGestureProfile?) {
        runOnUiThread {
            binding.tvActiveAppStatus.text = if (activeProfile != null) {
                "Active profile: ${activeProfile.appName} ($packageName)"
            } else {
                "Active app: $packageName (global defaults)"
            }
        }
    }

    // --- Binding Sections ---

    private fun bindHeaderButtons() {
        binding.btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnOverlayPermission.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Overlay permission already granted ✓", Toast.LENGTH_SHORT).show()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        binding.btnToggleDock.setOnClickListener {
            if (FloatingOverlayService.isRunning) {
                stopService(Intent(this, FloatingOverlayService::class.java))
                binding.btnToggleDock.postDelayed({ refreshDockButton() }, 150L)
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Grant Overlay permission first", Toast.LENGTH_SHORT).show()
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                    return@setOnClickListener
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    startOrStopFloatingDock()
                }
            }
        }
    }

    private fun startOrStopFloatingDock() {
        val intent = Intent(this, FloatingOverlayService::class.java)
        ContextCompat.startForegroundService(this, intent)
        binding.btnToggleDock.postDelayed({ refreshDockButton() }, 200L)
    }

    private fun bindSystemControls() {
        binding.btnHome.setOnClickListener { runControl { it.goHome() } }
        binding.btnBack.setOnClickListener { runControl { it.goBack() } }
        binding.btnRecents.setOnClickListener { runControl { it.openRecents() } }
        binding.btnNotif.setOnClickListener { runControl { it.openNotifications() } }
        binding.btnQuickSettings.setOnClickListener { runControl { it.openQuickSettings() } }
        binding.btnScreenshot.setOnClickListener { runControl { it.takeScreenshot() } }
        binding.btnLock.setOnClickListener { runControl { it.lockScreen() } }
        binding.btnPower.setOnClickListener { runControl { it.openPowerDialog() } }
        binding.btnSplit.setOnClickListener { runControl { it.toggleSplitScreen() } }
        binding.btnAllApps.setOnClickListener { runControl { it.openAllApps() } }
    }

    private fun bindGestureStudio() {
        binding.btnSwipeUp.setOnClickListener { runControl { it.swipeUp() } }
        binding.btnSwipeDown.setOnClickListener { runControl { it.swipeDown() } }
        binding.btnSwipeLeft.setOnClickListener { runControl { it.swipeLeft() } }
        binding.btnSwipeRight.setOnClickListener { runControl { it.swipeRight() } }
        binding.btnDoubleTap.setOnClickListener { runControl { it.doubleTapCenter() } }

        binding.gesturePad.onCustomSwipe = { x1, y1, x2, y2 ->
            runControl { it.customNormalizedSwipe(x1, y1, x2, y2) }
        }
        binding.gesturePad.onCustomTap = { x, y ->
            runControl { it.tapNormalized(x, y, "Pad Tap") }
        }

        // Swipe duration: 100..1000 ms
        binding.sbSwipeDuration.progress = (prefs.swipeDurationMs - 100L).toInt()
        binding.tvSwipeDuration.text = "${prefs.swipeDurationMs} ms"
        binding.sbSwipeDuration.setOnSeekBarChangeListener(simpleSeek { progress ->
            val ms = (progress + 100).toLong()
            prefs.swipeDurationMs = ms
            binding.tvSwipeDuration.text = "$ms ms"
        })

        // Swipe distance: 20..90 %
        binding.sbSwipeDistance.progress = prefs.swipeDistancePct - 20
        binding.tvSwipeDistance.text = "${prefs.swipeDistancePct}%"
        binding.sbSwipeDistance.setOnSeekBarChangeListener(simpleSeek { progress ->
            val pct = progress + 20
            prefs.swipeDistancePct = pct
            binding.tvSwipeDistance.text = "$pct%"
        })

        // Auto-scroll interval: 600..10000 ms (step 100ms)
        val intervalSteps = ((prefs.autoScrollIntervalMs - 600L) / 100L).toInt().coerceIn(0, 94)
        binding.sbAutoScrollInterval.progress = intervalSteps
        binding.tvAutoScrollInterval.text = formatSeconds(prefs.autoScrollIntervalMs)
        binding.sbAutoScrollInterval.setOnSeekBarChangeListener(simpleSeek { progress ->
            val ms = 600L + (progress * 100L)
            prefs.autoScrollIntervalMs = ms
            binding.tvAutoScrollInterval.text = formatSeconds(ms)
        })

        binding.btnAutoScroll.setOnClickListener {
            runControl {
                val running = it.toggleAutoScroll()
                updateAutoScrollButton(running)
            }
        }
    }

    private fun bindPreferences() {
        binding.sbBubbleSize.progress = prefs.bubbleSizeDp - 44
        binding.tvBubbleSize.text = "${prefs.bubbleSizeDp} dp"
        binding.sbBubbleSize.setOnSeekBarChangeListener(simpleSeek { progress ->
            val dp = progress + 44
            prefs.bubbleSizeDp = dp
            binding.tvBubbleSize.text = "$dp dp"
            notifyOverlayStyleChanged()
        })

        binding.sbBubbleAlpha.progress = prefs.bubbleAlphaPct - 35
        binding.tvBubbleAlpha.text = "${prefs.bubbleAlphaPct}%"
        binding.sbBubbleAlpha.setOnSeekBarChangeListener(simpleSeek { progress ->
            val pct = progress + 35
            prefs.bubbleAlphaPct = pct
            binding.tvBubbleAlpha.text = "$pct%"
            notifyOverlayStyleChanged()
        })

        binding.swHaptics.isChecked = prefs.hapticsEnabled
        binding.swHaptics.setOnCheckedChangeListener { _, isChecked ->
            prefs.hapticsEnabled = isChecked
        }

        binding.btnResetDefaults.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset defaults?")
                .setMessage("This resets gesture speeds, overlay styling, and restores the starter macros.")
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetDefaults()
                    bindGestureStudio()
                    bindPreferences()
                    binding.swSpeakReplies.isChecked = prefs.speakReplies
                    binding.swUpiGuard.isChecked = prefs.upiGuardEnabled
                    renderLanguageChips()
                    binding.swAutoSwitchProfiles.isChecked = prefs.autoSwitchProfiles
                    renderAppProfiles()
                    renderMacros()
                    notifyOverlayStyleChanged()
                    Toast.makeText(this, "Defaults restored", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun bindVoiceSection() {
        binding.btnVoiceCommand.setOnClickListener {
            startActivity(Intent(this, VoiceCommandActivity::class.java))
        }

        binding.swSpeakReplies.isChecked = prefs.speakReplies
        binding.swSpeakReplies.setOnCheckedChangeListener { _, checked ->
            prefs.speakReplies = checked
        }

        binding.swUpiGuard.isChecked = prefs.upiGuardEnabled
        binding.swUpiGuard.setOnCheckedChangeListener { _, checked ->
            prefs.upiGuardEnabled = checked
        }

        renderLanguageChips()

        binding.btnOpenAppPicker.setOnClickListener { showOpenAppPickerDialog() }
        binding.btnReadScreen.setOnClickListener {
            runControl { svc ->
                val text = svc.readScreenAloud()
                AlertDialog.Builder(this)
                    .setTitle("Visible Screen Text")
                    .setMessage(text)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
        binding.btnClickLabel.setOnClickListener { showClickLabelDialog() }
        binding.btnDrawShape.setOnClickListener { showDrawShapeDialog() }
        binding.btnOpenWebsite.setOnClickListener { showOpenWebsiteDialog() }
        binding.btnTrustedSources.setOnClickListener { showTrustedSourcesDialog() }
        binding.btnBuildProject.setOnClickListener { showBuildProjectDialog() }
        binding.btnUnknownSources.setOnClickListener {
            if (!AppLauncher(this).openUnknownSourcesSettings()) {
                Toast.makeText(this, "Could not open Unknown Apps settings", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun renderLanguageChips() {
        val row = binding.langChipRow
        row.removeAllViews()
        val selected = prefs.voiceLanguage
        binding.tvVoiceHint.text = selected.promptText
        val density = resources.displayMetrics.density

        IndianLanguage.entries.forEach { lang ->
            val isSel = lang == selected
            val chip = Button(this).apply {
                text = lang.shortLabel
                isAllCaps = false
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                val padH = (12 * density).toInt()
                setPadding(padH, 0, padH, 0)
                setBackgroundResource(if (isSel) R.drawable.bg_button_accent else R.drawable.bg_overlay_btn)
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (isSel) R.color.bg_root else R.color.text_primary
                    )
                )
                setOnClickListener {
                    prefs.voiceLanguage = lang
                    renderLanguageChips()
                    Toast.makeText(this@MainActivity, "Language: ${lang.nativeLabel}", Toast.LENGTH_SHORT).show()
                }
            }
            val lp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * density).toInt()
            ).apply {
                marginEnd = (6 * density).toInt()
            }
            row.addView(chip, lp)
        }
    }

    private fun showOpenAppPickerDialog() {
        val launcher = AppLauncher(this)
        val apps = launcher.listApps()
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Open App (${apps.size} installed)")
            .setItems(labels) { _, which ->
                val app = apps[which]
                if (!launcher.launch(app)) {
                    Toast.makeText(this, "Could not launch ${app.label}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDrawShapeDialog() {
        val shapes = DrawableShape.entries
        val names = shapes.map { it.displayName }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pick a Shape to Draw")
            .setItems(names) { _, which ->
                val shape = shapes[which]
                runControl { svc ->
                    val launcher = AppLauncher(this)
                    val drawApp = launcher.findDrawingApp()
                    if (drawApp != null) {
                        launcher.launch(drawApp)
                        Toast.makeText(this, "Opening ${drawApp.label} & drawing ${shape.displayName}...", Toast.LENGTH_SHORT).show()
                        svc.runVoiceChain(listOf(VoiceIntent.OpenApp(drawApp.label), VoiceIntent.DrawShape(shape)))
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle("No drawing app found")
                            .setMessage("Would you like to open Google Play Store to install a free drawing app like Sketchbook?")
                            .setPositiveButton("Open Play Store") { _, _ ->
                                launcher.openPlayStoreSearch("drawing app sketchbook")
                            }
                            .setNegativeButton("Draw Here") { _, _ ->
                                svc.drawShape(shape)
                            }
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showBuildProjectDialog() {
        val input = EditText(this).apply {
            hint = "e.g. Portfolio, Calculator, Todo, Cafe Landing"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Build Website or Open App Builder")
            .setView(input)
            .setPositiveButton("Build Website") { _, _ ->
                val prompt = input.text.toString().trim().ifEmpty { "My Custom Page" }
                val site = SiteBuilderEngine.generateAndSave(this, prompt)
                val opened = SiteBuilderEngine.openInBrowser(this, site.file)
                Toast.makeText(
                    this,
                    if (opened) "Opened ${site.templateName}" else "Saved to ${site.file.name}",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNeutralButton("App Builder") { _, _ ->
                val launcher = AppLauncher(this)
                val editor = launcher.findCodeEditorApp()
                if (editor != null) {
                    launcher.launch(editor)
                } else {
                    launcher.openPlayStoreSearch("Acode code editor")
                    Toast.makeText(this, "Opening Play Store to install a code editor", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showOpenWebsiteDialog() {
        val input = EditText(this).apply {
            hint = "e.g. f-droid.org or github.com/bharath01o"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Open Website in Browser")
            .setView(input)
            .setPositiveButton("Open") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) {
                    AppLauncher(this).openUrl(url)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTrustedSourcesDialog() {
        val input = EditText(this).apply {
            hint = "App or repo name (e.g. VLC, NewPipe)"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Search Trusted Sources")
            .setView(input)
            .setPositiveButton("F-Droid") { _, _ ->
                val q = input.text.toString().trim().ifEmpty { "sketch" }
                AppLauncher(this).openFDroidSearch(q)
            }
            .setNeutralButton("GitHub") { _, _ ->
                val q = input.text.toString().trim().ifEmpty { "android" }
                AppLauncher(this).openGitHubSearch(q)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showClickLabelDialog() {
        val input = EditText(this).apply {
            hint = "Button text (e.g. Send, Play, Search)"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Click Button by Label")
           
