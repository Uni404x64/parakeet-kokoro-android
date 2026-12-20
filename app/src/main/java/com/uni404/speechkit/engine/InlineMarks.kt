package com.uni404.speechkit.engine

import com.uni404.speechkit.engine.g2p.MisakiG2P

/**
 * Misaki's inline marks in the text box:
 *   [Kokoro](/kˈOkəɹO/)   say the word with exactly these phonemes
 *   [read](+2)            stress: -2 none, -1 weaker, +1 or +2 stronger, ±0.5 a little
 *   [pause 1.5s]          a pause of that length (or 500ms; [pause] alone is half a second)
 * Each mark becomes a letters-only placeholder word that the number and symbol cleanup
 * leaves alone, and Misaki swaps it back.
 */
object InlineMarks {
    private val LINK = Regex("\\[([^\\]]+)\\]\\(([^)]*)\\)")
    private val PAUSE = Regex("(?i)\\[pause(?:\\s+(\\d+(?:\\.\\d+)?)\\s*(ms|s|sec|seconds?)?)?\\]")

    class Marked(
        val text: String,
        val overrides: Map<String, MisakiG2P.Override>,
        /** [pause 1.5s] placeholders and their seconds. */
        val pauses: Map<String, Float> = emptyMap(),
    )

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
        val pauses = HashMap<String, Float>()
        val t2 = PAUSE.replace(t) { m ->
            val v = m.groupValues[1].toFloatOrNull() ?: 0.5f
            val sec = if (m.groupValues[2].lowercase() == "ms") v / 1000f else v
            val key = placeholder(n++)
            pauses[key] = sec.coerceIn(0.05f, 10f)
            " $key "
        }
        return Marked(t2, out, pauses)
    }

    /** The marked words as plain text, for the classic reader. */
    fun strip(text: String): String = PAUSE.replace(LINK.replace(text) { it.groupValues[1] }, " ")

    private fun stress(f: String): Double? = when (f) {
        "0.5", "+0.5" -> 0.5
        "-0.5" -> -0.5
        else -> f.removePrefix("+").toIntOrNull()?.toDouble()
    }

    fun isPlaceholder(w: String) = w.startsWith("zqx") && w.endsWith("xqz")

    /**
     * zqxaxqz, zqxbxqz ... letters only, so nothing in the cleanup splits or spells it. The
     * letters run a to y; [Dialogue] starts its own with a z so the two never meet.
     */
    internal fun placeholder(i: Int, prefix: String = "zqx"): String {
        val sb = StringBuilder(prefix)
        var k = i
        do { sb.append('a' + k % 25); k /= 25 } while (k > 0)
        return sb.append("xqz").toString()
    }
}
