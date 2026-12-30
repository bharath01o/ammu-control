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

    private val voicePermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val granted = results[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                toggleHandsFreeService()
            } else {
                Toast.makeText(this, "Microphone permission is required for hands-free listening", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = ControlPrefs(this)
        binding.tvSubtitle.text = "Control Suite v3.5 • Jarvis Voice + Calls + Memory • API ${Build.VERSION.SDK_INT}"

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

    private fun toggleHandsFreeService() {
        ContextCompat.startForegroundService(this, Intent(this, HandsFreeVoiceService::class.java))
        Toast.makeText(this, "Hands-free active — just say \"Jarvis\"", Toast.LENGTH_SHORT).show()
        binding.btnHandsFree.postDelayed({ refreshHandsFreeButton() }, 200L)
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

        binding.btnHandsFree.setOnClickListener {
            if (HandsFreeVoiceService.isRunning) {
                stopService(Intent(this, HandsFreeVoiceService::class.java))
                binding.btnHandsFree.postDelayed({ refreshHandsFreeButton() }, 180L)
            } else {
                val required = arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.CALL_PHONE,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.ANSWER_PHONE_CALLS
                )
                if (required.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
                    voicePermissionsLauncher.launch(arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.ANSWER_PHONE_CALLS
            ))
                } else {
                    toggleHandsFreeService()
                }
            }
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
            .setView(input)
            .setPositiveButton("Click") { _, _ ->
                val label = input.text.toString().trim()
                if (label.isNotEmpty()) {
                    runControl { svc ->
                        val ok = svc.clickButtonByLabel(label)
                        Toast.makeText(
                            this,
                            if (ok) "Clicked \"$label\"" else "Label not found: \"$label\"",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun bindProfilesSection() {
        binding.swAutoSwitchProfiles.isChecked = prefs.autoSwitchProfiles
        binding.swAutoSwitchProfiles.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoSwitchProfiles = isChecked
            val svc = QuickControlService.instance
            if (svc != null && svc.currentForegroundPackage.isNotEmpty()) {
                onForegroundAppChanged(svc.currentForegroundPackage, svc.activeProfile())
            }
        }
        binding.btnAddProfile.setOnClickListener { showAppProfileDialog() }
    }

    private fun renderAppProfiles() {
        val container = binding.profileListContainer
        container.removeAllViews()
        val profiles = prefs.getAppProfiles()
        val inflater = LayoutInflater.from(this)

        if (profiles.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No per-app profiles yet. Tap '+ Add' to tune swipe speed for any app."
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
                textSize = 12f
                setPadding(8, 8, 8, 8)
            }
            container.addView(empty)
            return
        }

        profiles.forEach { profile ->
            val row = inflater.inflate(R.layout.item_app_profile, container, false)
            row.findViewById<TextView>(R.id.tvProfileName).text = profile.appName
            row.findViewById<TextView>(R.id.tvProfilePackage).text = profile.packageName
            row.findViewById<TextView>(R.id.tvProfileSpecs).text = profile.summaryText()

            val sw = row.findViewById<SwitchCompat>(R.id.swProfileEnabled)
            sw.isChecked = profile.enabled
            sw.setOnCheckedChangeListener { _, checked ->
                prefs.toggleProfileEnabled(profile.id, checked)
            }

            row.findViewById<ImageButton>(R.id.btnProfileDelete).setOnClickListener {
                prefs.deleteProfile(profile.id)
                renderAppProfiles()
            }
            container.addView(row)
        }
    }

    private fun showAppProfileDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_app_profile, null)
        val etName = view.findViewById<EditText>(R.id.etProfileAppName)
        val etPkg = view.findViewById<EditText>(R.id.etProfilePackage)
        val sbDur = view.findViewById<SeekBar>(R.id.sbProfDuration)
        val tvDur = view.findViewById<TextView>(R.id.tvProfDuration)
        val sbDist = view.findViewById<SeekBar>(R.id.sbProfDistance)
        val tvDist = view.findViewById<TextView>(R.id.tvProfDistance)
        val sbScroll = view.findViewById<SeekBar>(R.id.sbProfScroll)
        val tvScroll = view.findViewById<TextView>(R.id.tvProfScroll)

        var durationMs = 220L
        var distancePct = 65
        var scrollMs = 3000L

        fun applyPreset(name: String, pkg: String, dur: Long, dist: Int, scroll: Long) {
            etName.setText(name)
            etPkg.setText(pkg)
            durationMs = dur
            distancePct = dist
            scrollMs = scroll
            sbDur.progress = (dur - 100L).toInt().coerceIn(0, 900)
            tvDur.text = "$dur ms"
            sbDist.progress = (dist - 20).coerceIn(0, 70)
            tvDist.text = "$dist%"
            sbScroll.progress = ((scroll - 600L) / 100L).toInt().coerceIn(0, 94)
            tvScroll.text = formatSeconds(scroll)
        }

        view.findViewById<Button>(R.id.chipIg).setOnClickListener {
            applyPreset("Instagram Reels", "com.instagram.android", 180L, 70, 3000L)
        }
        view.findViewById<Button>(R.id.chipYt).setOnClickListener {
            applyPreset("YouTube Shorts", "com.google.android.youtube", 200L, 68, 3500L)
        }
        view.findViewById<Button>(R.id.chipChrome).setOnClickListener {
            applyPreset("Chrome Reading", "com.android.chrome", 420L, 48, 4000L)
        }
        view.findViewById<Button>(R.id.chipWa).setOnClickListener {
            applyPreset("WhatsApp Chats", "com.whatsapp", 260L, 55, 2500L)
        }
        view.findViewById<Button>(R.id.chipReddit).setOnClickListener {
            applyPreset("Reddit Feed", "com.reddit.frontpage", 240L, 62, 3200L)
        }

        sbDur.setOnSeekBarChangeListener(simpleSeek { p ->
            durationMs = 100L + p
            tvDur.text = "$durationMs ms"
        })
        sbDist.setOnSeekBarChangeListener(simpleSeek { p ->
            distancePct = 20 + p
            tvDist.text = "$distancePct%"
        })
        sbScroll.setOnSeekBarChangeListener(simpleSeek { p ->
            scrollMs = 600L + (p * 100L)
            tvScroll.text = formatSeconds(scrollMs)
        })

        AlertDialog.Builder(this)
            .setTitle("New Per-App Gesture Profile")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val name = etName.text.toString().trim().ifEmpty { "Custom App" }
                val pkg = etPkg.text.toString().trim()
                if (pkg.isEmpty()) {
                    Toast.makeText(this, "Enter an Android package name", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                prefs.addOrUpdateProfile(
                    AppGestureProfile(
                        appName = name,
                        packageName = pkg,
                        swipeDurationMs = durationMs,
                        swipeDistancePct = distancePct,
                        autoScrollIntervalMs = scrollMs,
                        enabled = true
                    )
                )
                renderAppProfiles()
                Toast.makeText(this, "Saved profile for $name", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun bindMacroSection() {
        binding.btnNewMacro.setOnClickListener { showMacroBuilderDialog() }
        binding.btnStopMacro.setOnClickListener { QuickControlService.instance?.stopMacro() }
    }

    private fun bindLogSection() {
        binding.btnClearLog.setOnClickListener { QuickControlService.clearLog() }
    }

    // --- Macro UI & Builder Dialog ---

    private fun renderMacros() {
        val container = binding.macroListContainer
        container.removeAllViews()
        val macros = prefs.getMacros()
        val inflater = LayoutInflater.from(this)

        if (macros.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No macros yet. Tap '+ New' to build your first automation sequence."
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
                textSize = 12f
                setPadding(8, 8, 8, 8)
            }
            container.addView(empty)
            return
        }

        macros.forEach { macro ->
            val row = inflater.inflate(R.layout.item_macro, container, false)
            row.findViewById<TextView>(R.id.tvMacroName).text = macro.name
            row.findViewById<TextView>(R.id.tvMacroSummary).text = macro.summaryText()
            row.findViewById<ImageButton>(R.id.btnMacroRun).setOnClickListener {
                runControl { it.runMacro(macro) }
            }
            row.findViewById<ImageButton>(R.id.btnMacroDelete).setOnClickListener {
                prefs.deleteMacro(macro.id)
                renderMacros()
            }
            container.addView(row)
        }
    }

    private fun showMacroBuilderDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_macro_builder, null)
        val etName = view.findViewById<EditText>(R.id.etMacroName)
        val sbRepeat = view.findViewById<SeekBar>(R.id.sbRepeatCount)
        val tvRepeat = view.findViewById<TextView>(R.id.tvRepeatCount)
        val spAction = view.findViewById<Spinner>(R.id.spMacroAction)
        val sbDelay = view.findViewById<SeekBar>(R.id.sbStepDelay)
        val tvDelay = view.findViewById<TextView>(R.id.tvStepDelay)
        val btnAdd = view.findViewById<Button>(R.id.btnAddStep)
        val tvPreview = view.findViewById<TextView>(R.id.tvStepsPreview)

        val actions = MacroAction.entries
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            actions.map { it.label }
        )
        spAction.adapter = adapter

        val steps = mutableListOf<MacroStep>()
        var repeatCount = 1
        var stepDelayMs = 400L

        sbRepeat.setOnSeekBarChangeListener(simpleSeek { p ->
            repeatCount = p + 1
            tvRepeat.text = "${repeatCount}×"
        })

        sbDelay.setOnSeekBarChangeListener(simpleSeek { p ->
            stepDelayMs = 100L + (p * 100L)
            tvDelay.text = "$stepDelayMs ms"
        })

        btnAdd.setOnClickListener {
            val action = actions[spAction.selectedItemPosition]
            steps.add(MacroStep(action, stepDelayMs))
            tvPreview.text = steps.mapIndexed { idx, s ->
                "${idx + 1}. ${s.action.label}  (${s.delayMs} ms)"
            }.joinToString("\n")
        }

        AlertDialog.Builder(this)
            .setTitle("New Automation Macro")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val name = etName.text.toString().trim().ifEmpty { "Custom Macro" }
                if (steps.isEmpty()) {
                    Toast.makeText(this, "Add at least one step", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                prefs.addMacro(ControlMacro(name = name, steps = steps, repeatCount = repeatCount))
                renderMacros()
                Toast.makeText(this, "Saved \"$name\"", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // --- Status Helpers ---

    private fun refreshAllStatuses() {
        val svc = QuickControlService.instance
        refreshServiceBadge(svc != null)
        refreshDockButton()
        refreshHandsFreeButton()
        updateAutoScrollButton(svc?.isAutoScrolling == true)
        binding.btnOverlayPermission.text =
            if (Settings.canDrawOverlays(this)) "Overlay ✓" else "Overlay Perm"
    }

    private fun refreshServiceBadge(connected: Boolean) {
        if (connected) {
            binding.pillService.setBackgroundResource(R.drawable.bg_pill_active)
            binding.dotService.setBackgroundResource(R.drawable.bg_dot_active)
            binding.tvServiceStatus.text = "Active"
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active))
            binding.btnEnableAccessibility.text = "Access ✓"
        } else {
            binding.pillService.setBackgroundResource(R.drawable.bg_pill_inactive)
            binding.dotService.setBackgroundResource(R.drawable.bg_dot_inactive)
            binding.tvServiceStatus.text = "Offline"
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_inactive))
            binding.btnEnableAccessibility.text = "Accessibility"
        }
    }

    private fun refreshHandsFreeButton() {
        val active = HandsFreeVoiceService.isRunning
        binding.btnHandsFree.text = if (active) {
            "Stop Hands-Free Listening (Active)"
        } else {
            "Start Hands-Free (\"Jarvis\" Wake Word)"
        }
        binding.btnHandsFree.setTextColor(
            ContextCompat.getColor(this, if (active) R.color.accent_rose else R.color.accent_teal)
        )
    }

    private fun refreshDockButton() {
        binding.btnToggleDock.text =
            if (FloatingOverlayService.isRunning) "Hide Dock" else "Launch Dock"
    }

    private fun updateAutoScrollButton(running: Boolean) {
        binding.btnAutoScroll.text =
            if (running) "Stop Auto-Scroll Loop" else "Start Auto-Scroll Loop"
        binding.btnAutoScroll.setTextColor(
            ContextCompat.getColor(this, if (running) R.color.accent_rose else R.color.accent_teal)
        )
    }

    private fun updateLogView(entries: List<ActionLogEntry>) {
        if (entries.isEmpty()) {
            binding.tvActivityLog.text = "No actions logged yet."
            return
        }
        binding.tvActivityLog.text = entries.take(12).joinToString("\n") { entry ->
            val icon = if (entry.success) "✓" else "✗"
            "${entry.timestamp}  $icon  ${entry.label}"
        }
    }

    private fun notifyOverlayStyleChanged() {
        if (FloatingOverlayService.isRunning) {
            val intent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_REFRESH_STYLE
            }
            startService(intent)
        }
    }

    private fun runControl(action: (QuickControlService) -> Unit) {
        val service = QuickControlService.instance
        if (service != null) {
            action(service)
        } else {
            Toast.makeText(this, "Enable ammu in Accessibility Settings first", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatSeconds(ms: Long): String = String.format("%.1f s", ms / 1000f)

    private fun simpleSeek(onChanged: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) onChanged(progress)
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }
}
