package com.uni404.speechkit.edge

/**
 * Text rules for putting dictation into another app's text box, free of Android state so they
 * can be unit tested. (The spacing rules came over from the retired voice keyboard.)
 */
object EdgeText {
    private const val NO_SPACE_AFTER = "([{“‘"
    private const val NO_SPACE_BEFORE = ".,!?;:)]}…’”%"

    /**
     * What to put before dictated [text], given the character just before the cursor:
     * nothing at the start of a field, after a space or newline, or after an opening bracket;
     * nothing when the text starts with punctuation; otherwise one space.
     */
    fun prefix(before: Char?, text: String): String {
        if (text.isEmpty() || before == null) return ""
        if (before.isWhitespace() || before in NO_SPACE_AFTER) return ""
        if (text[0] in NO_SPACE_BEFORE) return ""
        return " "
    }

    /** A space after the dictation when it lands right in front of a word. */
    fun suffix(after: Char?, text: String): String {
        if (text.isEmpty() || after == null) return ""
        if (text.last().isWhitespace()) return ""
        return if (after.isLetterOrDigit()) " " else ""
    }

    /** Joins transcribed segments into one string with single spaces. */
    fun join(parts: List<String>): String = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Appends [more] to [base] with the same spacing rules. */
    fun append(base: String, more: String): String {
        val m = more.trim()
        if (m.isEmpty()) return base
        return base + prefix(base.lastOrNull(), m) + m
    }

    /** The first few words of [text] for the "Copied:" line: about 5 words, 40 characters at most. */
    fun preview(text: String, words: Int = 5, max: Int = 40): String {
        val w = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (w.isEmpty()) return ""
        var out = w.take(words).joinToString(" ")
        var cut = w.size > words
        if (out.length > max) { out = out.take(max).trimEnd(); cut = true }
        return if (cut) "$out…" else out
    }

    data class Splice(val text: String, val cursor: Int, val inserted: String)

    /**
     * [raw] put into [existing] at the selection [selStart]..[selEnd] (a selection is replaced;
     * -1 or anything out of range means the end), with spacing on both sides. [cursor] is right
     * after the inserted text, and [inserted] is exactly what went in, for the paste fallback.
     */
    fun splice(existing: String, selStart: Int, selEnd: Int, raw: String): Splice {
        val t = raw.trim()
        var a = if (selStart in 0..existing.length) selStart else existing.length
        var b = if (selEnd in 0..existing.length) selEnd else a
        if (a > b) { val x = a; a = b; b = x }
        if (t.isEmpty()) return Splice(existing, b, "")
        val ins = prefix(existing.getOrNull(a - 1), t) + t + suffix(existing.getOrNull(b), t)
        val out = existing.substring(0, a) + ins + existing.substring(b)
        return Splice(out, a + ins.length, ins)
    }
}
