package com.bharath.ammu

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class VoiceCommandActivity : AppCompatActivity() {

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val spoken = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    .orEmpty()
                handleTranscript(spoken)
            }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = ControlPrefs(this).voiceLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.bcp47)
            putExtra(RecognizerIntent.EXTRA_PROMPT, lang.promptText)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            toast("Speech recognition service unavailable on this device")
            finish()
        }
    }

    private fun handleTranscript(transcript: String) {
        val prefs = ControlPrefs(this)
        val chain = VoiceCommandParser.parseChain(transcript, prefs.getMacros())
        val svc = QuickControlService.instance
        val memory = JarvisMemory(this)
        val phone = PhoneController(this)

        if (chain.size == 1) {
            when (val single = chain.first()) {
                is VoiceIntent.OpenApp -> {
                    val launcher = AppLauncher(this)
                    val app = launcher.findBestMatch(single.appName)
                    if (app != null) {
                        launcher.launch(app)
                        memory.recordLastApp(app.label)
                        toast("Opening ${app.label}")
                        svc?.speakIfEnabled("Opening ${app.label}")
                    } else {
                        launcher.openPlayStoreSearch(single.appName)
                        toast("${single.appName} not found — opening Play Store")
                    }
                    return
                }
                VoiceIntent.OpenLastApp -> {
                    val last = memory.getLastApp()
                    val app = last?.let { AppLauncher(this).findBestMatch(it) }
                    if (app != null) {
                        AppLauncher(this).launch(app)
                        toast("Opening ${app.label}")
                        svc?.speakIfEnabled("Opening ${app.label}")
                    } else {
                        toast("No previous app remembered yet")
                    }
                    return
                }
                is VoiceIntent.CallContact -> {
                    val res = phone.callContactOrNumber(single.query)
                    toast(res.spokenMessage)
                    svc?.speakIfEnabled(res.spokenMessage)
                    return
                }
                is VoiceIntent.CallLast -> {
                    val res = phone.callLast(single.filterType)
                    toast(res.spokenMessage)
                    svc?.speakIfEnabled(res.spokenMessage)
                    return
                }
                is VoiceIntent.ReadCallLog -> {
                    val res = phone.readCallLogSummary(single.filterType)
                    toast(res.spokenMessage)
                    svc?.speakIfEnabled(res.spokenMessage)
                    return
                }
                VoiceIntent.OpenCallLog -> {
                    val res = phone.openCallLog()
                    toast(res.spokenMessage)
                    return
                }
                VoiceIntent.AnswerCall -> {
                    val res = phone.answerCall()
                    toast(res.spokenMessage)
                    return
                }
                VoiceIntent.EndCall -> {
                    val res = phone.endCall()
                    toast(res.spokenMessage)
                    return
                }
                is VoiceIntent.RememberFact -> {
                    memory.save(single.fact)
                    toast("Remembered: ${single.fact}")
                    svc?.speakIfEnabled("Got it. I will remember that.")
                    return
                }
                is VoiceIntent.RecallMemory -> {
                    val hits = memory.search(single.query)
                    val msg = if (hits.isEmpty()) "No memory found for ${single.query}" else hits.first().text
                    toast(msg)
                    svc?.speakIfEnabled(msg)
                    return
                }
                VoiceIntent.ListMemories -> {
                    val all = memory.getAll()
                    val msg = if (all.isEmpty()) "Memory is empty."
                    else "I remember: " + all.take(5).joinToString(". ") { it.text }
                    toast(msg)
                    svc?.speakIfEnabled(msg)
                    return
                }
                is VoiceIntent.ForgetMemory -> {
                    val removed = memory.forget(single.query)
                    val msg = if (removed > 0) "Forgot $removed memory item." else "Nothing found matching ${single.query}."
                    toast(msg)
                    svc?.speakIfEnabled(msg)
                    return
                }
                VoiceIntent.ClearMemories -> {
                    memory.clearAll()
                    toast("Cleared all saved memories")
                    svc?.speakIfEnabled("Cleared all saved memories.")
                    return
                }
                is VoiceIntent.InstallApp -> {
                    AppLauncher(this).openPlayStoreSearch(single.appName)
                    toast("Opening Play Store for ${single.appName}")
                    return
                }
                is VoiceIntent.OpenWebsite -> {
                    AppLauncher(this).openUrl(single.url)
                    toast("Opening ${single.url}")
                    return
                }
                is VoiceIntent.SearchFDroid -> {
                    AppLauncher(this).openFDroidSearch(single.query)
                    toast("Searching F-Droid for ${single.query}")
                    return
                }
                is VoiceIntent.SearchGitHub -> {
                    AppLauncher(this).openGitHubSearch(single.query)
                    toast("Searching GitHub for ${single.query}")
                    return
                }
                VoiceIntent.OpenUnknownSourcesSettings -> {
                    AppLauncher(this).openUnknownSourcesSettings()
                    toast("Opening Install Unknown Apps settings")
                    return
                }
                is VoiceIntent.BuildWebsite -> {
                    val site = SiteBuilderEngine.generateAndSave(this, single.description)
                    SiteBuilderEngine.openInBrowser(this, site.file)
                    toast("Built ${site.templateName}: ${site.file.name}")
                    svc?.speakIfEnabled("Built your ${site.templateName}")
                    return
                }
                is VoiceIntent.BuildApp -> {
                    val launcher = AppLauncher(this)
                    val editor = launcher.findCodeEditorApp()
                    if (editor != null) {
                        launcher.launch(editor)
                        toast("Opening ${editor.label} to build ${single.description}")
                    } else {
                        launcher.openPlayStoreSearch("Acode code editor")
                        toast("Opening Play Store to install a code editor")
                    }
                    return
                }
                VoiceIntent.EnableDock -> {
                    ContextCompat.startForegroundService(this, Intent(this, FloatingOverlayService::class.java))
                    toast("Dock launched")
                    return
                }
                VoiceIntent.DisableDock -> {
                    stopService(Intent(this, FloatingOverlayService::class.java))
                    toast("Dock hidden")
                    return
                }
                else -> Unit
            }
        }

        if (svc == null) {
            toast("Enable Accessibility Service first for screen controls")
            return
        }

        if (chain.size > 1) {
            toast("Running ${chain.size} steps...")
        }
        svc.runVoiceChain(chain)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
