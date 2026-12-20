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
 * - Live dictation ([live]) skips the joining, so text still shows at every pause. It also
 *   never lets one open speech part grow without end (non-stop talking, or room noise that
 *   holds the speech detector open): past [SOFT_SEC] it cuts at the next breath-sized dip in
 *   loudness, and at [HARD_SEC] it cuts at the quietest 20 ms in the last half second. The
 *   detector's own cap sits above that as a backstop, so its blind cut never comes first.
 *   [draftAudio] hands out the open part so the caller can show live words before the cut.
 */
class Transcriber(
    private val engine: Engine,
    /** Added to every timestamp, so a restarted dictation keeps counting up. */
    private val offsetSec: Float = 0f,
    private val live: Boolean = false,
    /** Silero speech threshold; live dictation takes it from Settings → Mic noise filter. */
    private val vadThreshold: Float = Engine.VAD_THRESHOLD_NORMAL,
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
    /** Set at [finish]: what's read from then on is the dictation's end. */
    private var finishing = false
    /** Live end clean-up, for the log: pieces with no real sound, and trailing audio cut. */
    var tailDropped = 0; private set
    var tailTrimmedMs = 0L; private set

    // Live only: where the open speech part starts, and how much of it is already committed.
    /** Samples handed to the VAD so far (absolute sample number of the next window). */
    private var vadFed = 0L
    private var open = false
    private var openStart = 0L
    /** Audio before this was already read by a cut inside a still-open speech part. */
    private var cutAt = 0L
    private var lastSegEnd = 0L
    // 20 ms loudness frames of the most recent second, for finding a clean place to cut.
    private val frameRms = FloatArray(FRAMES)
    private val frameEnd = LongArray(FRAMES)
    private var frames = 0
    private var frameSumSq = 0f
    private var frameFill = 0
    /** Changes each time text is committed, so a late live draft can tell it's stale. */
    @Volatile var commits = 0; private set
    /** Counts cuts made by the loudness rule (not the speech detector), for the HUD flash. */
    @Volatile var forcedCuts = 0; private set

    init {
        engine.ensureAsr() // pick CPU or NPU first, so the pass length matches
        limit = (engine.passSeconds() * RATE).toInt()
        // Live dictation never re-reads the whole recording, so old audio can always be let go:
        // memory stays flat over hours instead of holding up to 10 minutes before the first word.
        if (live) audio.droppable = true
        val maxSec = if (live) minOf(BACKSTOP_SEC, engine.vadMaxSeconds()) else engine.vadMaxSeconds()
        vad = engine.newVad(maxSec, vadThreshold)
    }

    fun accept(samples: FloatArray) {
        samplesIn += samples.size
        for (x in samples) { val a = kotlin.math.abs(x); if (a > peak) peak = a }
        val buf = if (pending.isEmpty()) samples else pending + samples
        // Live: the newest [STOP_HOLD] samples wait, so the stop tap can be left out at finish.
        val hold = if (live) STOP_HOLD else 0
        var off = 0
        while (buf.size - off >= window + hold) {
            feed(buf, off)
            off += window
        }
        pending = buf.copyOfRange(off, buf.size)
        trim()
    }

    /** One VAD window of [buf] from [off]: into the kept audio, the VAD, and the loudness frames. */
    private fun feed(buf: FloatArray, off: Int) {
        val w = buf.copyOfRange(off, off + window)
        audio.append(w)
        vad.acceptWaveform(w)
        if (live) addFrames(buf, off)
        vadFed += window
        drain()
        if (live) watchOpen()
    }

    fun finish() {
        // Live: the last 150 ms hold the tap (or the release) that stopped the dictation. Drop it.
        var rest = if (live) pending.copyOf(maxOf(0, pending.size - STOP_HOLD)) else pending
        var off = 0
        while (rest.size - off >= window) { feed(rest, off); off += window }
        rest = rest.copyOfRange(off, rest.size)
        if (rest.isNotEmpty()) {
            audio.append(rest)
            vad.acceptWaveform(rest + FloatArray(window - rest.size))
        }
        pending = FloatArray(0)
        finishing = true
        vad.flush()
        drain()
        vad.release()
        waiting?.let { read(it) }
        waiting = null
        if (!live && speechParts == 0 && audio.keptFromStart && samplesIn > RATE && peak > 0.001f) {
            // The VAD heard nothing (speech under loud music, say): read the whole clip anyway.
            usedFallback = true
            read(0L until samplesIn)
        }
        Log.i(TAG, "transcribe: ${summary()}")
    }

    fun cancel() = runCatching { vad.release() }

    val speechNow: Boolean get() = runCatching { vad.isSpeechDetected() }.getOrDefault(false)

    /** Where the not-yet-committed part of the open speech starts. */
    private fun segStart(): Long = maxOf(openStart, cutAt, lastSegEnd, audio.start)

    /**
     * Live only: a copy of the open, uncommitted speech (at least [DRAFT_MIN_SEC], at most one
     * pass), for a preview decode, or null. Call it on the same thread as [accept].
     */
    fun draftAudio(): FloatArray? {
        if (!live || !open) return null
        val end = vadFed
        var a = segStart()
        if (end - a < (DRAFT_MIN_SEC * RATE).toLong()) return null
        a = maxOf(a, end - minOf(limit.toLong(), (DRAFT_MAX_SEC * RATE).toLong()))
        return audio.slice(a, end)
    }

    /** Collect 20 ms RMS frames of one VAD window (live only). */
    private fun addFrames(buf: FloatArray, off: Int) {
        for (i in off until off + window) {
            val x = buf[i]
            frameSumSq += x * x
            if (++frameFill == FRAME) {
                val k = frames % FRAMES
                frameRms[k] = kotlin.math.sqrt(frameSumSq / FRAME)
                frameEnd[k] = vadFed + (i - off + 1)
                frames++
                frameSumSq = 0f
                frameFill = 0
            }
        }
    }

    private fun frameAt(back: Int): Int = ((frames - 1 - back) % FRAMES + FRAMES) % FRAMES

    /** Live only: track the open speech part and cut it at a quiet spot when it runs long. */
    private fun watchOpen() {
        val now = speechNow
        if (now && !open) openStart = maxOf(audio.start, vadFed - (OPEN_LOOKBACK_SEC * RATE).toLong())
        open = now
        if (!open || frames < FRAMES) return
        val len = vadFed - segStart()
        if (len >= (HARD_SEC * RATE).toLong()) {
            // the quietest 20 ms in the last half second
            var best = 0
            for (b in 1 until HARD_WINDOW_FRAMES) if (frameRms[frameAt(b)] < frameRms[frameAt(best)]) best = b
            cut(frameEnd[frameAt(best)] - FRAME / 2)
        } else if (len >= (SOFT_SEC * RATE).toLong()) {
            // a dip: the frame two back is the lowest of its five neighbours and well under
            // the last second's average, like a breath or the gap between two words
            var mean = 0f
            for (b in 0 until FRAMES) mean += frameRms[b]
            mean /= FRAMES
            val mid = frameRms[frameAt(2)]
            var lowest = true
            for (b in 0..4) if (b != 2 && frameRms[frameAt(b)] < mid) lowest = false
            if (lowest && mid <= mean * DIP_RATIO) cut(frameEnd[frameAt(2)] - FRAME / 2)
        }
    }

    private fun cut(at: Long) {
        val a = segStart()
        if (at <= a + RATE / 2) return
        forcedCuts++
        read(a until at)
        cutAt = at
    }

    /** One line on what each step saw, for logs and for an empty result. */
    fun summary(): String =
        "%.1f s of audio, loudest %.2f, %d speech parts read in %d passes, %d with text (%d chars), %d blank%s".format(
            samplesIn / RATE.toFloat(), peak, speechParts, passes, textParts, textChars, blankParts,
            if (usedFallback) ", no speech detected so it read the whole clip" else "",
        ) + if (live) ", end trimmed %d ms, %d noise-only end piece(s) skipped".format(tailTrimmedMs, tailDropped) else ""

    private fun drain() {
        while (!vad.empty()) {
            val seg = vad.front()
            val s0 = seg.start.toLong()
            val s1 = s0 + seg.samples.size
            vad.pop()
            speechParts++
            audio.droppable = true
            val pad = (PAD_SEC * RATE).toLong()
            var a = (s0 - pad).coerceAtLeast(audio.start)
            val b = (s1 + pad).coerceAtMost(audio.end)
            // Live: part of this speech was already read at a quiet-spot cut; read the rest only.
            if (live && cutAt > a) a = cutAt
            if (live) lastSegEnd = maxOf(lastSegEnd, s1)
            if (b > a) add(a until b)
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
        var keepFrom = minOf(waiting?.first ?: Long.MAX_VALUE, audio.end - limit - 3L * RATE)
        if (live && open) keepFrom = minOf(keepFrom, segStart() - (PAD_SEC * RATE).toLong())
        audio.dropBefore(keepFrom)
    }

    /** Reads one range of the recording, in overlapping passes if it's longer than one. */
    private fun read(range: LongRange) {
        var r = range
        if (r.isEmpty()) return
        var samples = audio.slice(r.first, r.last + 1) ?: return
        if (live && finishing) {
            // The last piece of a dictation: no trailing noise or stop tap for Parakeet to turn into words.
            val keep = TailTrim.keep(samples)
            if (keep == 0) { tailDropped++; blankParts++; return }
            if (keep < samples.size) {
                tailTrimmedMs += (samples.size - keep) * 1000L / RATE
                samples = samples.copyOf(keep)
                r = r.first until r.first + keep
            }
        }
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
        if (live) commits++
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
        // live dictation
        const val SOFT_SEC = 10f
        const val HARD_SEC = 15f
        const val BACKSTOP_SEC = 20f
        const val FRAME = 320                 // 20 ms
        const val FRAMES = 50                 // one second of frames
        const val HARD_WINDOW_FRAMES = 25     // 500 ms
        const val DIP_RATIO = 0.5f
        const val OPEN_LOOKBACK_SEC = 0.5f
        const val DRAFT_MIN_SEC = 1f
        const val DRAFT_MAX_SEC = 16f
        /** Live: 150 ms held back from the VAD, so the stop tap at the very end can be dropped. */
        const val STOP_HOLD = 2400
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
