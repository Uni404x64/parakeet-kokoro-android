package com.uni404.speechkit.engine

/**
 * More than one voice in one text, read with no reload (only the style vector changes):
 *   [alice]Hello there.[/alice]   that voice for the tagged part ([/] also ends it)
 *   Emma: Where were you?         that voice for the line, when the name is a voice
 *   "Quoted speech"               a second voice, when Settings asks for one
 * Names match a voice of your own, a code like bf_alice, or a voice's name (English first).
 * Each switch becomes a placeholder word that [TextPacker.pack] turns into a new piece.
 */
object Dialogue {
    /** Back to the main voice. */
    const val MAIN = -1
    /** Back to whichever voice was speaking before the quote. */
    const val BACK = -2

    class Marked(val text: String, val voices: Map<String, Int>)

    private val TAG = Regex("\\[(/?)([A-Za-z][A-Za-z0-9_ ]{0,29})?]")
    private val LINE = Regex("^([ \\t]*)([A-Z][A-Za-z0-9_]{0,19}(?: [A-Z][A-Za-z0-9_]{0,19})?)[ \\t]*:[ \\t]+(.+)$", RegexOption.MULTILINE)
    private val QUOTE = Regex("\"([^\"\\n]{2,}?)\"|“([^”\\n]{2,}?)”")

    fun mark(text: String, resolve: (String) -> Voice?, quoteVoice: Voice? = null): Marked {
        val map = HashMap<String, Int>()
        var n = 0
        fun ph(id: Int): String { val k = InlineMarks.placeholder(n++, "zqxz"); map[k] = id; return " $k " }
        var t = TAG.replace(text) { m ->
            val close = m.groupValues[1] == "/"
            val name = m.groupValues[2].trim()
            when {
                close && (name.isEmpty() || resolve(name) != null) -> ph(MAIN)
                !close && name.isNotEmpty() && !name.equals("pause", true) -> resolve(name)?.let { ph(it.id) } ?: m.value
                else -> m.value
            }
        }
        t = LINE.replace(t) { m ->
            val v = resolve(m.groupValues[2]) ?: return@replace m.value
            m.groupValues[1] + ph(v.id) + m.groupValues[3] + ph(MAIN)
        }
        if (quoteVoice != null) t = QUOTE.replace(t) { m -> ph(quoteVoice.id) + m.value + ph(BACK) }
        return Marked(t, map)
    }
}
