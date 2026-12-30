package com.bharath.ammu

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

class AmmuSpeaker(context: Context) {

    private var ready = false
    private var pendingText: String? = null
    private var pendingLang: IndianLanguage = IndianLanguage.ENGLISH
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .build()
        )
        .build()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = (status == TextToSpeech.SUCCESS)
        if (ready) {
            pendingText?.let {
                val lang = pendingLang
                pendingText = null
                speak(it, lang)
            }
        }
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { audio?.abandonAudioFocusRequest(focus) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { audio?.abandonAudioFocusRequest(focus) }
        })
    }

    fun speak(text: String, language: IndianLanguage) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!ready) {
            pendingText = clean
            pendingLang = language
            return
        }
        val locale = language.toLocale()
        val result = tts.isLanguageAvailable(locale)
        if (result >= TextToSpeech.LANG_AVAILABLE) {
            tts.language = locale
        } else {
            tts.language = IndianLanguage.ENGLISH.toLocale()
        }
        audio?.requestAudioFocus(focus)
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "ammu-${System.nanoTime()}")
    }

    fun stop() {
        tts.stop()
        audio?.abandonAudioFocusRequest(focus)
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
