package com.uni404.speechkit.engine

/**
 * Cuts prepared text into the pieces Kokoro reads in one pass, and says how long a pause
 * follows each one. Kokoro's melody needs room (a lone short sentence sounds clipped) but
 * rushes past its 510-phoneme window, so short sentences are packed together up to about
 * 160 to 260 characters. Breaks prefer sentence ends, then ; : and dashes, then commas,
 * and a heading, list item or paragraph always ends a piece so it never runs into the next.
 */
object TextPacker {
    /** [voiceId]: another voice for this piece (dialogue), or null for the main one. */
    data class Piece(val text: String, val pauseMs: Int, val voiceId: Int? = null)

    const val MIN = 160
    const val MAX = 260

    const val PAUSE_CLAUSE = 120
    const val PAUSE_SENTENCE = 300
    const val PAUSE_ITEM = 380
    const val PAUSE_PARAGRAPH = 600
    const val PAUSE_HEADING = 650
    /** A quick breath where one voice hands over to another. */
    const val PAUSE_VOICE = 150

    /** Placeholder words from [structure] and [InlineMarks] that end a block. */
    const val HEADING = "zqxheadxqz"
    const val ITEM = "zqxitemxqz"

    private val SENTENCE_END = Regex("(?<=[.!?…])[\"”')\\]]*\\s+")

    /**
     * Headings and list items in pasted text (Markdown or plain bullets) get end markers, and
     * Markdown's own symbols go: **bold**, _italics_, `code`, [links](url), > quotes.
     */
    fun structure(text: String): String {
        val out = StringBuilder()
        for (raw in text.lines()) {
            var l = raw.trimEnd()
            var marker: String? = null
            Regex("^\\s{0,3}#{1,6}\\s+(.*)$").matchEntire(l)?.let { l = it.groupValues[1].trimEnd('#', ' '); marker = HEADING }
            Regex("^\\s*(?:[-*+•●▪◦‣]|\\d{1,3}[.)])\\s+(.*)$").matchEntire(l)?.let { if (marker == null) { l = it.groupValues[1]; marker = ITEM } }
            l = l.replace(Regex("^\\s*>+\\s?"), "")
            l = l.replace(Regex("\\[([^\\]]+)]\\((?:https?:|www\\.|/|#)[^)]*\\)"), "$1")
            l = l.replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2")
            l = l.replace(Regex("(?<![\\w*])[*_](?!\\s)(.+?)(?<!\\s)[*_](?![\\w*])"), "$1")
            l = l.replace(Regex("`([^`]*)`"), "$1")
            if (Regex("^\\s*([-*_=])\\1{2,}\\s*$").matches(l)) l = ""
            out.append(l)
            if (marker != null && l.isNotBlank()) out.append(' ').append(marker)
            out.append('\n')
        }
        return out.toString()
    }

    /**
     * [pauses]: InlineMarks' [pause 1s] placeholders and their seconds. [voices]: Dialogue's
     * switch placeholders and the voice each one starts.
     */
    fun pack(
        text: String, pauses: Map<String, Float> = emptyMap(), min: Int = MIN, max: Int = MAX,
        voices: Map<String, Int> = emptyMap(),
    ): List<Piece> {
        val out = ArrayList<Piece>()
        // a hard-wrapped line that carries on in lowercase is the same sentence
        val text = text.replace(Regex("(?<=[\\p{L}\\d,])[ \\t]*\\n(?![ \\t]*\\n)[ \\t]*(?=\\p{Ll})"), " ")
        // blocks end at a blank line, a heading or item marker, a pause mark, or a line break
        val boundary = Regex(buildString {
            append("\\n\\s*\\n|")
            append(Regex.escape(HEADING)).append('|').append(Regex.escape(ITEM))
            for (k in pauses.keys) append('|').append(Regex.escape(k))
            for (k in voices.keys) append('|').append(Regex.escape(k))
            append("|\\n")
        })
        var last = 0
        var voice: Int? = null
        val stack = ArrayList<Int?>()
        for (m in boundary.findAll(text)) {
            val pause = when {
                m.value == HEADING -> PAUSE_HEADING
                m.value == ITEM -> PAUSE_ITEM
                m.value in pauses -> (pauses.getValue(m.value) * 1000).toInt()
                m.value in voices -> PAUSE_VOICE
                m.value.count { it == '\n' } >= 2 -> PAUSE_PARAGRAPH
                else -> PAUSE_SENTENCE
            }
            block(text.substring(last, m.range.first), pause, min, max, out, voice)
            voices[m.value]?.let { id ->
                voice = when (id) {
                    Dialogue.MAIN -> { stack.clear(); null }
                    Dialogue.BACK -> if (stack.isEmpty()) null else stack.removeAt(stack.lastIndex)
                    else -> { stack += voice; id }
                }
            }
            last = m.range.last + 1
        }
        block(text.substring(last), PAUSE_PARAGRAPH, min, max, out, voice)
        return out
    }

    private fun block(raw: String, endPause: Int, min: Int, max: Int, out: MutableList<Piece>, voice: Int?) {
        val t = raw.trim()
        if (t.isEmpty()) {
            // a lone mark: lengthen the pause before it
            if (out.isNotEmpty()) {
                val p = out.removeAt(out.lastIndex)
                out += p.copy(pauseMs = maxOf(p.pauseMs, endPause))
            }
            return
        }
        val sentences = t.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }
        val pieces = ArrayList<Pair<String, Int>>()
        val sb = StringBuilder()
        fun flush(pause: Int) { if (sb.isNotBlank()) pieces += sb.toString().trim() to pause; sb.clear() }
        for (s in sentences) {
            if (s.length > max) {
                flush(PAUSE_SENTENCE)
                for ((part, p) in splitLong(s, min, max)) pieces += part to p
                continue
            }
            if (sb.isNotEmpty() && sb.length + 1 + s.length > max) flush(PAUSE_SENTENCE)
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
        }
        flush(PAUSE_SENTENCE)
        // a short last piece joins the one before it when they fit together
        if (pieces.size > 1 && pieces.last().first.length < min / 3 &&
            pieces[pieces.size - 2].first.length + 1 + pieces.last().first.length <= max &&
            pieces[pieces.size - 2].second == PAUSE_SENTENCE
        ) {
            val b = pieces.removeAt(pieces.lastIndex); val a = pieces.removeAt(pieces.lastIndex)
            pieces += "${a.first} ${b.first}" to b.second
        }
        for ((i, p) in pieces.withIndex()) out += Piece(p.first, if (i == pieces.lastIndex) endPause else p.second, voice)
    }

    /** One run-on sentence: cut at ; : and dashes first, then commas, then spaces. */
    private fun splitLong(s: String, min: Int, max: Int): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var rest = s
        while (rest.length > max) {
            val window = rest.substring(0, max)
            val cut = listOf(Regex("[;:—–](?=\\s)"), Regex(",(?=\\s)"))
                .firstNotNullOfOrNull { re -> re.findAll(window).map { it.range.last + 1 }.lastOrNull { it >= min / 2 } }
            val at = cut ?: window.lastIndexOf(' ').takeIf { it > min / 2 } ?: max
            out += rest.substring(0, at).trim() to PAUSE_CLAUSE
            rest = rest.substring(at).trim()
        }
        if (rest.isNotEmpty()) out += rest to PAUSE_SENTENCE
        return out
    }
}
