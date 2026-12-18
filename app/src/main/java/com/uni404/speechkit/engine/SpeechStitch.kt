package com.uni404.speechkit.engine

/**
 * Pure helpers for turning Parakeet's per-token output into words with times, joining
 * overlapping chunks at a timestamp seam, and splitting text back into sentences.
 * No Android code here, so it can be tested on its own.
 */
object SpeechStitch {
    /** A word with its start and end in seconds, on the whole recording's clock. */
    data class Word(val text: String, val start: Float, val end: Float)

    private const val SPACE_MARK = '\u2581' // SentencePiece word-start mark

    /**
     * Rebuilds words from tokens. A token that starts with the word-start mark (or a
     * space) opens a new word; anything else (word pieces, punctuation) joins the
     * current one. [base] moves the times onto the whole recording's clock, and
     * [chunkEnd] closes the last word. Returns null when the times are missing.
     */
    fun words(tokens: Array<String>, timestamps: FloatArray, base: Float, chunkEnd: Float): List<Word>? {
        if (tokens.isEmpty() || timestamps.size != tokens.size) return null
        val out = ArrayList<Word>()
        var text = StringBuilder()
        var start = 0f
        fun close(end: Float) {
            val t = text.toString().trim()
            if (t.isNotEmpty()) out.add(Word(t, start, maxOf(end, start)))
            text = StringBuilder()
        }
        for (i in tokens.indices) {
            val tok = tokens[i]
            val opens = tok.startsWith(SPACE_MARK) || tok.startsWith(" ") || text.isEmpty()
            val at = base + timestamps[i]
            if (opens) { close(at); start = at }
            text.append(tok.replace(SPACE_MARK, ' ').let { if (opens) it.trimStart() else it })
        }
        close(chunkEnd)
        return out
    }

    /**
     * Joins chunk [a] and the next chunk [b], whose audio overlaps between [bStart] and
     * [aEnd]. The seam sits in the middle of the overlap: [a]'s words before it, [b]'s
     * words from it on. Words are never matched by text alone, so a real "no, no" stays;
     * the only drop is one word that both chunks heard at the same moment right at the seam.
     */
    fun stitch(a: List<Word>, b: List<Word>, aEnd: Float, bStart: Float): List<Word> {
        val seam = (aEnd + bStart) / 2f
        val left = a.filter { (it.start + it.end) / 2f < seam }
        val right = b.filter { (it.start + it.end) / 2f >= seam }.toMutableList()
        val last = left.lastOrNull()
        val first = right.firstOrNull()
        if (last != null && first != null && plain(last.text) == plain(first.text) &&
            kotlin.math.abs(first.start - last.start) < 0.35f
        ) right.removeAt(0)
        return left + right
    }

    /** Splits words into sentences at . ? ! so each line keeps its own time. */
    fun sentences(words: List<Word>): List<List<Word>> {
        val out = ArrayList<List<Word>>()
        var cur = ArrayList<Word>()
        for (w in words) {
            cur.add(w)
            if (w.text.trimEnd('"', '\'', ')', '”', '’').lastOrNull() in setOf('.', '?', '!')) { out.add(cur); cur = ArrayList() }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    fun join(words: List<Word>): String = words.joinToString(" ") { it.text }

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Where to cut [total] samples into passes of at most [limit] samples, each one
     * overlapping the next by [overlap]. One pass when it fits.
     */
    fun passes(total: Int, limit: Int, overlap: Int): List<IntRange> {
        if (total <= limit) return listOf(0 until total)
        val step = (limit - overlap).coerceAtLeast(limit / 2)
        val out = ArrayList<IntRange>()
        var s = 0
        while (true) {
            val e = minOf(total, s + limit)
            out.add(s until e)
            if (e >= total) break
            s += step
        }
        return out
    }
}
