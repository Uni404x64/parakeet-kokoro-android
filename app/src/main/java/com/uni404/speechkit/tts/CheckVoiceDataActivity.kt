package com.uni404.speechkit.tts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.SpeechKitApp

/**
 * Android's questions to a text-to-speech engine, answered without showing anything:
 * is the voice data there (Kokoro's files), what should the Play button say, and where to
 * get the voice data (the app's own first-run download).
 */
class CheckVoiceDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            TextToSpeech.Engine.ACTION_CHECK_TTS_DATA -> {
                val ready = runCatching { SpeechKitApp.engine(applicationContext).ttsInstalled() }.getOrDefault(false)
                val locales = arrayListOf("eng-USA", "eng-GBR")
                val data = Intent()
                    .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, if (ready) locales else arrayListOf())
                    .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, if (ready) arrayListOf() else locales)
                setResult(if (ready) TextToSpeech.Engine.CHECK_VOICE_DATA_PASS else TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL, data)
            }
            TextToSpeech.Engine.ACTION_GET_SAMPLE_TEXT -> {
                setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, SAMPLE))
            }
            TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA -> {
                // The app opens on its setup screen when Kokoro isn't downloaded yet.
                runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                setResult(RESULT_OK)
            }
            else -> setResult(RESULT_CANCELED)
        }
        finish()
    }

    private companion object {
        const val SAMPLE = "This is SpeechKit 404, reading with Kokoro, right on your phone."
    }
}
