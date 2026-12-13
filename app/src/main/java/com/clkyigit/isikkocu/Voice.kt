package com.clkyigit.isikkocu

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Önerileri telefonun dilinde sesli okur. */
class Voice(context: Context) : TextToSpeech.OnInitListener {
    private var ready = false
    private val tts = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val r = tts.setLanguage(Locale.getDefault())
        ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        if (!ready) ready = tts.setLanguage(Locale.ENGLISH) >= TextToSpeech.LANG_AVAILABLE
        tts.setSpeechRate(1.05f)
    }

    fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guzelfoto")
    }

    fun stop() {
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()
}
