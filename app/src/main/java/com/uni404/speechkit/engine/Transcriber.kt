package com.uni404.speechkit.engine

import android.util.Log
import com.k2fsa.sherpa.onnx.Vad

data class Segment(val startSec: Float, val endSec: Float, val text: String)

/**
 * Silero VAD cuts the audio into speech chunks (max ~20 s each, which is
 * what Parakeet and its NPU build like), then Parakeet transcribes each one.
 * Feed it audio with [accept]; call [finish] at the end.
 */
class Transcriber(
    private val engine: Engine,
    /** Added to every timestamp, so a restarted dictation keeps counting up. */
    private val offsetSec: Float = 0f,
    private val onSegment: (Segment) -> Unit,
) {
    private val vad: Vad
    private val window = 512
    private var pending = FloatArray(0)

    // What happened at each step, so an empty transcript can say why.
    var samplesIn = 0L; private set
    var peak = 0f; private set
    var speechParts = 0; private set
    var blankParts = 0; private set
    var textParts = 0; private set
    var usedFallback = false; private set
    var textChars = 0; private set

    /**
     * Until the VAD finds any speech, keep the audio (up to [FALLBACK_MAX_SAMPLES]) so we
     * can still run Parakeet over it in plain chunks if the VAD hears nothing at all,
     * for example speech under loud music.
     */
    private var held: ArrayList<FloatArray>? = ArrayList()
    private var heldSamples = 0L

    init {
        engine.ensureAsr() // pick CPU or NPU first, so the chunk size matches
        vad = engine.newVad(engine.chunkSeconds())
    }

    fun accept(samples: FloatArray) {
        samplesIn += samples.size
        for (x in samples) { val a = kotlin.math.abs(x); if (a > peak) peak = a }
        held?.let { h ->
            if (heldSamples + samples.size <= FALLBACK_MAX_SAMPLES) { h.add(samples.copyOf()); heldSamples += samples.size }
            else { held = null }
        }
        var buf = if (pending.isEmpty()) samples else pending + samples
        var off = 0
        while (buf.size - off >= window) {
            vad.acceptWaveform(buf.copyOfRange(off, off + window))
            off += window
            drain()
        }
        pending = buf.copyOfRange(off, buf.size)
    }

    fun finish() {
        if (pending.isNotEmpty()) {
            vad.acceptWaveform(pending + FloatArray(window - pending.size))
            pending = FloatArray(0)
        }
        vad.flush()
        drain()
        vad.release()
        val h = held
        if (speechParts == 0 && h != null && heldSamples > 16000 && peak > 0.001f) {
            // The VAD heard nothing: transcribe the audio in plain fixed-size chunks instead.
            usedFallback = true
            val all = FloatArray(heldSamples.toInt())
            var o = 0
            for (c in h) { c.copyInto(all, o); o += c.size }
            val step = (engine.chunkSeconds() * 16000).toInt().coerceAtLeast(16000)
            var start = 0
            while (start < all.size) {
                val end = minOf(all.size, start + step)
                emit(start.toLong(), all.copyOfRange(start, end))
                start = end
            }
        }
        held = null
        Log.i(TAG, "transcribe: ${summary()}")
    }

    fun cancel() = runCatching { vad.release() }

    val speechNow: Boolean get() = runCatching { vad.isSpeechDetected() }.getOrDefault(false)

    /** One line on what each step saw, for logs and for an empty result. */
    fun summary(): String =
        "%.1f s of audio, loudest %.2f, %d speech parts, %d with text (%d chars), %d blank%s".format(
            samplesIn / 16000f, peak, speechParts, textParts, textChars, blankParts, if (usedFallback) ", no speech detected so it read the whole clip" else "",
        )

    private fun drain() {
        while (!vad.empty()) {
            val seg = vad.front()
            vad.pop()
            speechParts++
            held = null; heldSamples = 0
            emit(seg.start, seg.samples)
        }
    }

    private fun emit(startSample: Long, samples: FloatArray) {
        val text = engine.recognize(samples)
        if (text.isNotBlank()) {
            textParts++
            textChars += text.length
            val start = offsetSec + startSample / 16000f
            onSegment(Segment(start, start + samples.size / 16000f, text))
        } else blankParts++
    }

    private companion object {
        const val TAG = "SpeechKit"
        const val FALLBACK_MAX_SAMPLES = 16000L * 60 * 10 // 10 minutes
    }
}

object TextFormat {
    fun plain(segments: List<Segment>): String =
        segments.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()

    fun paragraphs(segments: List<Segment>): String {
        // New paragraph after a pause of 2 s or more
        val sb = StringBuilder()
        var lastEnd = -10f
        for (s in segments) {
            if (sb.isNotEmpty()) sb.append(if (s.startSec - lastEnd >= 2f) "\n\n" else " ")
            sb.append(s.text.trim())
            lastEnd = s.endSec
        }
        return sb.toString()
    }

    fun timestamped(segments: List<Segment>): String =
        segments.joinToString("\n") { "[${clock(it.startSec)}] ${it.text.trim()}" }

    fun clock(sec: Float): String {
        val t = sec.toInt()
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
