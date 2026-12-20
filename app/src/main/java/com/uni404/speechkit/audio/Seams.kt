package com.uni404.speechkit.audio

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * How Kokoro's pieces join. Each piece is cut to the speech itself (Kokoro pads both ends
 * with silence of uneven length), given a few-millisecond fade so the cut can't click, and
 * followed by a pause that fits the text: a clause, a sentence, a list item, a paragraph.
 * A pause can carry a faint room tone (about -60 dBFS) instead of digital zero, so it sounds
 * like someone taking a breath rather than the track muting.
 */
object Seams {
    private const val THRESH = 0.004f // about -48 dBFS
    private const val FADE_MS = 6
    private const val MARGIN_MS = 15

    /**
     * Cuts [a] to its speech. [padLead]/[padTail] are how many samples Kokoro spent on the
     * silent start and end tokens; the cut never goes deeper than those (plus a little), so a
     * soft first or last sound is never eaten.
     */
    fun trim(a: FloatArray, rate: Int, padLead: Int, padTail: Int): FloatArray {
        val r = speech(a, rate, padLead, padTail)
        if (r.first == 0 && r.last == a.size - 1) return a
        val out = a.copyOfRange(r.first, r.last + 1)
        fade(out, rate)
        return out
    }

    /** Where the speech in [a] starts and ends (see [trim]); the whole of [a] when unsure. */
    fun speech(a: FloatArray, rate: Int, padLead: Int, padTail: Int): IntRange {
        if (a.size < rate / 20) return a.indices
        val win = rate / 200 // 5 ms
        val margin = rate * MARGIN_MS / 1000
        val leadLimit = (padLead + win * 4).coerceIn(0, a.size / 2)
        val tailLimit = (padTail + win * 4).coerceIn(0, a.size / 2)
        var start = 0
        while (start + win <= leadLimit && rms(a, start, win) < THRESH) start += win
        var end = a.size
        while (end - win >= a.size - tailLimit && rms(a, end - win, win) < THRESH) end -= win
        start = (start - margin).coerceAtLeast(0)
        end = (end + margin).coerceAtMost(a.size)
        if (end - start < win * 4) return a.indices
        return start until end
    }

    fun fade(a: FloatArray, rate: Int) {
        val n = minOf(rate * FADE_MS / 1000, a.size / 2)
        for (i in 0 until n) {
            val g = i.toFloat() / n
            a[i] *= g
            a[a.size - 1 - i] *= g
        }
    }

    /** [ms] of silence, or of faint room tone when [roomTone]. */
    fun pause(ms: Int, rate: Int, roomTone: Boolean, rnd: Random = Random.Default): FloatArray {
        val n = (rate.toLong() * ms / 1000).toInt().coerceAtLeast(0)
        val out = FloatArray(n)
        if (!roomTone || n == 0) return out
        // white noise through a gentle low-pass: soft, roomy, not hiss
        var lp = 0f
        for (i in 0 until n) {
            lp += 0.18f * ((rnd.nextFloat() * 2 - 1) - lp)
            out[i] = lp
        }
        val r = rms(out, 0, n).coerceAtLeast(1e-9f)
        val scale = 0.001f / r // -60 dBFS
        for (i in 0 until n) out[i] *= scale
        fade(out, rate)
        return out
    }

    fun rms(a: FloatArray, from: Int, len: Int): Float {
        var s = 0.0
        val end = minOf(a.size, from + len)
        for (i in from until end) s += a[i] * a[i].toDouble()
        return sqrt(s / maxOf(1, end - from)).toFloat()
    }
}
