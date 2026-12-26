package com.uni404.speechkit.tts

import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.Voices
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kokoro as one of Android's text-to-speech engines (Settings → Text-to-speech → Preferred
 * engine), for any app that reads aloud: e-book readers, Select to Speak, TalkBack.
 *
 * It uses the app's own [com.uni404.speechkit.engine.Engine], so the same Kokoro, Misaki
 * pronunciation, text cleanup, Studio polish and voices; the engine's lock keeps the app and
 * this service from running Kokoro at the same moment. Audio streams sentence by sentence as
 * 16-bit PCM. Kokoro stays loaded between requests and is freed after the idle time set in
 * Settings → Voices.
 */
class KokoroTtsService : TextToSpeechService() {
    // Lazy: TextToSpeechService.onCreate() already asks for a language.
    private val prefs by lazy { Prefs(applicationContext) }
    private val stopped = AtomicBoolean(false)
    @Volatile private var language = arrayOf("eng", "USA", "")

    override fun onCreate() {
        loadCustomVoices()
        super.onCreate()
    }

    private fun loadCustomVoices() {
        if (Voices.custom.isEmpty()) runCatching {
            Voices.custom = com.uni404.speechkit.data.CustomVoices(applicationContext.filesDir).load()
        }
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        SystemVoices.status(lang, country)

    override fun onGetLanguage(): Array<String> = language

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val st = SystemVoices.status(lang, country)
        if (st >= TextToSpeech.LANG_AVAILABLE) language = arrayOf("eng", SystemVoices.normalCountry(country), "")
        return st
    }

    override fun onGetVoices(): List<android.speech.tts.Voice> {
        loadCustomVoices()
        val features = if (SpeechKitApp.engine(applicationContext).ttsInstalled()) emptySet()
        else setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        return SystemVoices.all().map { v ->
            android.speech.tts.Voice(
                SystemVoices.name(v), Locale("en", if (v.british) "GB" else "US"),
                android.speech.tts.Voice.QUALITY_HIGH, android.speech.tts.Voice.LATENCY_NORMAL, false, features,
            )
        }
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (SystemVoices.byName(voiceName) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int =
        if (SystemVoices.byName(voiceName) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        if (SystemVoices.status(lang, country) < TextToSpeech.LANG_AVAILABLE) return null
        return SystemVoices.name(SystemVoices.default(prefs.systemVoice, prefs.voiceId, country))
    }

    override fun onStop() { stopped.set(true) }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped.set(false)
        Idle.cancel()
        try {
            synthesize(request, callback)
        } finally {
            Idle.schedule(applicationContext, prefs.ttsIdleMinutes)
        }
    }

    private fun synthesize(request: SynthesisRequest, callback: SynthesisCallback) {
        val text = (request.charSequenceText ?: request.text)?.toString().orEmpty()
        if (text.isBlank()) { callback.done(); return }
        val engine = SpeechKitApp.engine(applicationContext)
        if (!engine.ttsInstalled()) { callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET); return }
        loadCustomVoices()
        val voice: Voice = SystemVoices.byName(request.voiceName)
            ?: SystemVoices.default(prefs.systemVoice, prefs.voiceId, request.country?.takeIf { it.isNotEmpty() } ?: language[1])
        val speed = SystemVoices.rate(request.speechRate)
        try {
            val rate = engine.ttsSampleRate(voice)
            if (callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
            val prepared = engine.prepareText(text, voice)
            val pieces = engine.pieces(prepared, voice).flatMap { SystemVoices.sentences(it) }
            val polish = engine.newPolish()
            val max = callback.maxBufferSize
            fun push(a: FloatArray): Boolean {
                if (stopped.get()) return false
                val bytes = SystemVoices.pcm16(a)
                for ((off, len) in SystemVoices.slices(bytes.size, max)) {
                    if (stopped.get()) return false
                    if (callback.audioAvailable(bytes, off, len) != TextToSpeech.SUCCESS) { stopped.set(true); return false }
                }
                return true
            }
            for (p in pieces) {
                if (stopped.get()) break
                engine.speakPiece(voice, prepared, p, speed, polish, null) { push(it) }
            }
            if (!stopped.get()) callback.done()
        } catch (t: Throwable) {
            Log.e(TAG, "System TTS synthesis failed", t)
            if (!stopped.get()) callback.error(TextToSpeech.ERROR_SYNTHESIS)
        }
    }

    /** Frees Kokoro after the system voice has been quiet for the set minutes. */
    private object Idle {
        private val handler = Handler(Looper.getMainLooper())
        fun cancel() = handler.removeCallbacksAndMessages(null)
        fun schedule(ctx: android.content.Context, minutes: Int) {
            cancel()
            if (minutes <= 0) return
            val ms = minutes * 60_000L
            handler.postDelayed({
                // Off the main thread: it waits for any generation still running.
                Thread { SpeechKitApp.engine(ctx).releaseTtsIfIdle(ms) }.start()
            }, ms + 1000)
        }
    }

    private companion object { const val TAG = "KokoroTts" }
}
