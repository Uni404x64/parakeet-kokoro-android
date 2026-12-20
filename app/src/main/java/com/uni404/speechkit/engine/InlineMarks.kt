package com.uni404.speechkit.engine

import com.uni404.speechkit.engine.g2p.MisakiG2P

/**
 * Misaki's inline marks in the text box:
 *   [Kokoro](/kˈOkəɹO/)   say the word with exactly these phonemes
 *   [read](+2)            stress: -2 none, -1 weaker, +1 or +2 stronger, ±0.5 a little
 * Each mark becomes a letters-only placeholder word that the number and symbol cleanup
 * leaves alone, and Misaki swaps it back.
 */
object InlineMarks {
    private val LINK = Regex("\\[([^\\]]+)\\]\\(([^)]*)\\)")

    class Marked(val text: String, val overrides: Map<String, MisakiG2P.Override>)

    fun extract(text: String): Marked {
        val out = HashMap<String, MisakiG2P.Override>()
        var n = 0
        val t = LINK.replace(text) { m ->
            val word = m.groupValues[1]
            val f = m.groupValues[2].trim()
            val ov = when {
                f.length > 1 && f.startsWith("/") -> MisakiG2P.Override(word, phonemes = f.trim('/').replace(" ", ""))
                else -> stress(f)?.let { MisakiG2P.Override(word, stress = it) }
            } ?: return@replace word
            val key = placeholder(n++)
            out[key] = ov
            " $key "
        }
        return Marked(t, out)
    }

    /** The marked words as plain text, for the classic reader. */
    fun strip(text: String): String = LINK.replace(text) { it.groupValues[1] }

    private fun stress(f: String): Double? = when (f) {
        "0.5", "+0.5" -> 0.5
        "-0.5" -> -0.5
        else -> f.removePrefix("+").toIntOrNull()?.toDouble()
    }

    fun isPlaceholder(w: String) = w.startsWith("zqx") && w.endsWith("xqz")

    /** zqxa, zqxb ... letters only, so nothing in the cleanup splits or spells it. */
    private fun placeholder(i: Int): String {
        val sb = StringBuilder("zqx")
        var k = i
        do { sb.append('a' + k % 26); k /= 26 } while (k > 0)
        return sb.append("xqz").toString()
    }
}
