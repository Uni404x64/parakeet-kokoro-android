package com.uni404.speechkit.engine

import android.util.Log
import com.k2fsa.sherpa.onnx.Vad

data class Segment(val startSec: Float, val endSec: Float, val text: String)

/**
 * Silero VAD finds the speech, then Parakeet transcribes it. Feed it 16 kHz audio with
 * [accept]; call [finish] at the end.
 *
 * - Each speech part is padded by [PAD_SEC] of real audio on both sides, so the first and
 *   last syllables aren't clipped.
 * - Parts with short gaps between them are joined (up to [Engine.passSeconds]: a minute on
 *   the CPU, the NPU's fixed window there) before Parakeet reads them, so a sentence isn't
 *   split mid-way and doesn't get a stray period at a cut.
 * - Audio longer than one pass is read in overlapping pieces and joined at a timestamp seam.
 * - The result is split back into sentences, each with its own time.
 * - Live dictation ([live]) skips the joining, so text still shows at every pause.
 */
class Transcriber(
    private val engine: Engine,
    /** Added to every timestamp, so a restarted dictation keeps counting up. */
    private val offsetSec: Float = 0f,
    private val live: Boolean = false,
    private val onSegment: (Segment) -> Unit,
) {
    private val vad: Vad
    private val window = 512
    private var pending = FloatArray(0)
    private val limit: Int
    private val audio = AudioWindow()
    /** A padded speech range waiting to see whether the next part joins it. */
    private var waiting: LongRange? = null

    // What happened at each step, so an empty transcript can say why.
    var samplesIn = 0L; private set
    var peak = 0f; private set
    var speechParts = 0; private set
    var blankParts = 0; private set
    var textParts = 0; private set
    var usedFallback = false; private set
    var textChars = 0; private set
    private var passes = 0

    init {
        engine.ensureAsr() // pick CPU or NPU first, so the pass length matches
        limit = (engine.passSeconds() * RATE).toInt()
        vad = engine.newVad(engine.vadMaxSeconds())
    }

    fun accept(samples: FloatArray) {
        samplesIn += samples.size
        for (x in samples) { val a = kotlin.math.abs(x); if (a > peak) peak = a }
        audio.append(samples)
        val buf = if (pending.isEmpty()) samples else pending + samples
        var off = 0
        while (buf.size - off >= window) {
            vad.acceptWaveform(buf.copyOfRange(off, off + window))
            off += window
            drain()
        }
        pending = buf.copyOfRange(off, buf.size)
        trim()
    }

    fun finish() {
        if (pending.isNotEmpty()) {
            vad.acceptWaveform(pending + FloatArray(window - pending.size))
            pending = FloatArray(0)
        }
        vad.flush()
        drain()
        vad.release()
        waiting?.let { read(it) }
        waiting = null
        if (speechParts == 0 && audio.keptFromStart && samplesIn > RATE && peak > 0.001f) {
            // The VAD heard nothing (speech under loud music, say): read the whole clip anyway.
            usedFallback = true
            read(0L until samplesIn)
        }
        Log.i(TAG, "transcribe: ${summary()}")
    }

    fun cancel() = runCatching { vad.release() }

    val speechNow: Boolean get() = runCatching { vad.isSpeechDetected() }.getOrDefault(false)

    /** One line on what each step saw, for logs and for an empty result. */
    fun summary(): String =
        "%.1f s of audio, loudest %.2f, %d speech parts read in %d passes, %d with text (%d chars), %d blank%s".format(
            samplesIn / RATE.toFloat(), peak, speechParts, passes, textParts, textChars, blankParts,
            if (usedFallback) ", no speech detected so it read the whole clip" else "",
        )

    private fun drain() {
        while (!vad.empty()) {
            val seg = vad.front()
            val s0 = seg.start.toLong()
            val s1 = s0 + seg.samples.size
            vad.pop()
            speechParts++
            audio.droppable = true
            val pad = (PAD_SEC * RATE).toLong()
            val a = (s0 - pad).coerceAtLeast(audio.start)
            val b = (s1 + pad).coerceAtMost(audio.end)
            add(a until b)
        }
    }

    private fun add(r: LongRange) {
        if (live) { read(r); return }
        val w = waiting
        if (w == null) { waiting = r; return }
        val gap = r.first - (w.last + 1)
        val joined = w.first..maxOf(w.last, r.last)
        if (gap < (JOIN_GAP_SEC * RATE).toLong() && joined.last - joined.first + 1 <= limit) {
            waiting = joined
        } else {
            read(w)
            // Padding can overlap the part before; don't read that audio twice.
            waiting = maxOf(r.first, w.last + 1)..r.last
        }
    }

    /** Keeps only the audio a coming pass can still need. */
    private fun trim() {
        val keepFrom = minOf(waiting?.first ?: Long.MAX_VALUE, audio.end - limit - 3L * RATE)
        audio.dropBefore(keepFrom)
    }

    /** Reads one range of the recording, in overlapping passes if it's longer than one. */
    private fun read(r: LongRange) {
        if (r.isEmpty()) return
        val samples = audio.slice(r.first, r.last + 1) ?: return
        val overlap = (OVERLAP_SEC * RATE).toInt()
        var words: List<SpeechStitch.Word> = emptyList()
        var plain = StringBuilder()
        var timed = true
        var prevEnd = 0f
        for ((i, p) in SpeechStitch.passes(samples.size, limit, overlap).withIndex()) {
            val base = (r.first + p.first) / RATE.toFloat()
            val end = (r.first + p.last + 1) / RATE.toFloat()
            val res = engine.recognizeTokens(samples.copyOfRange(p.first, p.last + 1))
            passes++
            if (res.text.isNotBlank()) { if (plain.isNotEmpty()) plain.append(' '); plain.append(res.text) }
            val w = SpeechStitch.words(res.tokens, res.timestamps, base, end)
            if (w == null) timed = false
            else words = if (i == 0) w else SpeechStitch.stitch(words, w, prevEnd, base)
            prevEnd = end
        }
        val startSec = offsetSec + r.first / RATE.toFloat()
        val endSec = offsetSec + (r.last + 1) / RATE.toFloat()
        if (timed && words.isNotEmpty()) {
            textParts++
            for (s in SpeechStitch.sentences(words)) {
                val text = SpeechStitch.join(s)
                textChars += text.length + 1
                onSegment(Segment(offsetSec + s.first().start, offsetSec + s.last().end, text))
            }
        } else if (plain.isNotBlank()) {
            // No token times from this model: fall back to one line for the whole range.
            textParts++
            textChars += plain.length
            onSegment(Segment(startSec, endSec, plain.toString()))
        } else blankParts++
    }

    /**
     * The recent part of the recording, by absolute sample number, so a padded or joined
     * range can be cut out again after the VAD has handed its own copy over.
     */
    private class AudioWindow {
        private var buf = FloatArray(16000 * 8)
        private var size = 0
        var start = 0L; private set
        val end get() = start + size
        /** True while nothing has been dropped, so the whole clip can still be re-read. */
        var keptFromStart = true; private set

        fun append(x: FloatArray) {
            if (size + x.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + x.size))
            x.copyInto(buf, size)
            size += x.size
        }

        fun dropBefore(abs: Long) {
            // Before any speech, keep up to the fallback limit so the whole clip can be re-read.
            val n = (abs - start).coerceIn(0L, size.toLong()).toInt()
            if (n <= 0) return
            if (keptFromStart && size <= FALLBACK_MAX_SAMPLES && !droppable) return
            keptFromStart = false
            buf.copyInto(buf, 0, n, size)
            size -= n
            start += n
        }

        /** Set once speech has been found; until then the clip is kept for the fallback. */
        var droppable = false

        fun slice(from: Long, to: Long): FloatArray? {
            val a = (from - start).toInt()
            val b = (to - start).toInt()
            if (a < 0 || b > size || a >= b) return null
            return buf.copyOfRange(a, b)
        }
    }

    private companion object {
        const val TAG = "SpeechKit"
        const val RATE = 16000
        const val PAD_SEC = 0.28f
        const val JOIN_GAP_SEC = 0.3f
        const val OVERLAP_SEC = 3.5f
        const val FALLBACK_MAX_SAMPLES = 16000 * 60 * 10 // 10 minutes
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
