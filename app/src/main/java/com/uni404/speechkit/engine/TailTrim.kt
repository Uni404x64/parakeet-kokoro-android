package com.uni404.speechkit.engine

import kotlin.math.sqrt

/**
 * Cleans up the very end of a live dictation before Parakeet reads it. Fed raw room noise, a
 * stretch of trailing silence or the thump of the stop tap, Parakeet can invent words after you
 * finished ("phantom tails"). So the last piece is cut back to the last 20 ms frame that holds
 * real sound, plus a small margin, and a lone short burst after a quiet gap at the very end (a
 * tap or a knock, not a word) is ignored. A piece with no real sound at all is not read.
 */
object TailTrim {
    const val FRAME = 320            // 20 ms at 16 kHz
    const val MARGIN = 2400          // keep 150 ms after the last sound
    /** A burst this short (frames)... */
    private const val BURST_MAX = 3
    /** ...after this long a quiet gap (frames)... */
    private const val GAP_MIN = 5
    /** ...this close to the end (frames) is a tap, not speech. */
    private const val END_ZONE = 20
    private const val ABS_MIN = 0.003f // about -50 dBFS

    /** How many samples of [x] to keep; 0 means nothing in it is worth reading. */
    fun keep(x: FloatArray): Int {
        val n = x.size / FRAME
        if (n < 3) return x.size
        val rms = FloatArray(n) { f ->
            var s = 0f
            for (i in f * FRAME until (f + 1) * FRAME) s += x[i] * x[i]
            sqrt(s / FRAME)
        }
        val sorted = rms.sortedArray()
        val floor = sorted[n / 10]
        val top = sorted[n - 1]
        val thr = maxOf(ABS_MIN, minOf(floor * 2.5f, top * 0.25f), top * 0.05f)

        var i = n - 1
        while (i >= 0) {
            if (rms[i] <= thr) { i--; continue }
            // A run of loud frames ending at i: is it a lone tap near the end?
            var start = i
            while (start > 0 && rms[start - 1] > thr) start--
            val run = i - start + 1
            var gap = 0
            var j = start - 1
            while (j >= 0 && rms[j] <= thr) { gap++; j-- }
            val nearEnd = n - 1 - i < END_ZONE
            if (run <= BURST_MAX && gap >= GAP_MIN && nearEnd) { i = start - 1; continue }
            return minOf(x.size, (i + 1) * FRAME + MARGIN)
        }
        return 0
    }
}
