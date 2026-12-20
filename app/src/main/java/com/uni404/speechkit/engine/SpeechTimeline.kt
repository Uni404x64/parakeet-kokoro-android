package com.uni404.speechkit.engine

import kotlin.math.max
import kotlin.math.min

/**
 * When each word is said in one reading, on the audio's own clock. Kokoro tells us how many
 * 25 ms frames it spent on every phoneme, so a word's time is the frames of its phonemes,
 * moved by whatever was cut off the front and by everything already played.
 */
class SpeechTimeline(val rate: Int = KokoroOrt.SAMPLE_RATE) {
    data class TimedWord(val text: String, val startMs: Int, val endMs: Int, val sentence: Int)

    /** Samples handed to the player and the file so far. */
    @Volatile var samples = 0L
        private set
    private val list = ArrayList<TimedWord>()
    private var sentence = 0

    @Synchronized fun words(): List<TimedWord> = list.toList()
    @Synchronized fun advance(n: Int) { samples += n }

    /** A new piece of text starts a new line in the reader view. */
    @Synchronized fun breakSentence() { if (list.isNotEmpty() && list.last().sentence == sentence) sentence++ }

    /**
     * One Kokoro pass. [frames] per token id, [src] the phoneme index for ids 1.., [owner] the
     * word index per phoneme, [trimmed] samples cut off the front, [at] the timeline sample
     * where this pass's audio begins.
     */
    @Synchronized
    fun addPass(words: List<String>, owner: IntArray, offset: Int, src: IntArray, frames: LongArray, trimmed: Int, at: Long) {
        if (frames.size != src.size + 2) return
        val start = IntArray(words.size) { Int.MAX_VALUE }
        val end = IntArray(words.size) { -1 }
        var cum = frames[0]
        for (j in src.indices) {
            val f0 = cum
            cum += frames[j + 1]
            val w = owner.getOrElse(offset + src[j]) { -1 }
            if (w < 0) continue
            start[w] = min(start[w], f0.toInt()); end[w] = max(end[w], cum.toInt())
        }
        fun ms(frame: Int) = (((at + frame.toLong() * KokoroOrt.FRAME - trimmed).coerceAtLeast(at)) * 1000 / rate).toInt()
        for (w in words.indices) {
            if (end[w] < 0) continue
            val t = words[w]
            if (t.isEmpty()) continue
            // punctuation rides on the word before it
            if (t.none { it.isLetterOrDigit() } && list.isNotEmpty()) {
                val last = list.removeAt(list.lastIndex)
                list += last.copy(text = last.text + t, endMs = max(last.endMs, ms(end[w])))
            } else list += TimedWord(t, ms(start[w]), ms(end[w]), sentence)
            if (t.lastOrNull()?.let { it in ".!?…" } == true) sentence++
        }
    }

    companion object {
        /**
         * SubRip subtitles, one line per cue: each sentence is cut into the fewest lines of at
         * most [maxChars] and [maxMs], of about equal length, so no word is left on its own.
         */
        fun srt(words: List<TimedWord>, maxChars: Int = 42, maxMs: Int = 5000): String {
            val cues = ArrayList<List<TimedWord>>()
            var i = 0
            while (i < words.size) {
                var j = i
                while (j < words.size && words[j].sentence == words[i].sentence) j++
                val s = words.subList(i, j)
                val chars = s.sumOf { it.text.length + 1 } - 1
                val dur = s.last().endMs - s.first().startMs
                val n = maxOf((chars + maxChars - 1) / maxChars, (dur + maxMs - 1) / maxMs, 1)
                val target = chars.toDouble() / n
                val startCues = cues.size
                var cue = ArrayList<TimedWord>()
                var len = 0
                for (w in s) {
                    val add = if (cue.isEmpty()) w.text.length else len + 1 + w.text.length
                    // close a line once it reaches its share, or before it would run too long
                    if (cue.isNotEmpty() && cues.size - startCues < n - 1 &&
                        (add > maxChars || len >= target || w.endMs - cue.first().startMs > maxMs)
                    ) { cues += cue; cue = ArrayList(); len = 0 }
                    len = if (cue.isEmpty()) w.text.length else len + 1 + w.text.length
                    cue += w
                }
                if (cue.isNotEmpty()) cues += cue
                i = j
            }
            val sb = StringBuilder()
            for ((k, c) in cues.withIndex()) {
                sb.append(k + 1).append('\n')
                sb.append(stamp(c.first().startMs)).append(" --> ").append(stamp(c.last().endMs)).append('\n')
                sb.append(c.joinToString(" ") { it.text }).append("\n\n")
            }
            return sb.toString()
        }

        fun stamp(ms: Int): String =
            "%02d:%02d:%02d,%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    }
}
