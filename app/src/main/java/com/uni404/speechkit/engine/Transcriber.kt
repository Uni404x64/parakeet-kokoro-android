package com.uni404.speechkit.engine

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

    init {
        engine.ensureAsr() // pick CPU or NPU first, so the chunk size matches
        vad = engine.newVad(engine.chunkSeconds())
    }

    fun accept(samples: FloatArray) {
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
    }

    fun cancel() = runCatching { vad.release() }

    val speechNow: Boolean get() = runCatching { vad.isSpeechDetected() }.getOrDefault(false)

    private fun drain() {
        while (!vad.empty()) {
            val seg = vad.front()
            vad.pop()
            val text = engine.recognize(seg.samples)
            if (text.isNotBlank()) {
                val start = offsetSec + seg.start / 16000f
                onSegment(Segment(start, start + seg.samples.size / 16000f, text))
            }
        }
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
