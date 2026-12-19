package com.uni404.speechkit.ime

import android.view.inputmethod.EditorInfo

/** Small text rules for the voice keyboard, kept free of Android state so they can be unit-tested. */
object Spacing {
    private const val NO_SPACE_AFTER = "([{“‘"
    private const val NO_SPACE_BEFORE = ".,!?;:)]}…’”%"

    /**
     * What to put before dictated [text], given the character just before the cursor:
     * nothing at the start of a field, after a space or newline, or after an opening bracket;
     * nothing when the text starts with punctuation; otherwise one space.
     */
    fun prefix(before: CharSequence?, text: String): String {
        if (text.isEmpty()) return ""
        val b = before?.lastOrNull() ?: return ""
        if (b.isWhitespace() || b in NO_SPACE_AFTER) return ""
        if (text[0] in NO_SPACE_BEFORE) return ""
        return " "
    }

    /** Joins transcribed segments into one string with single spaces. */
    fun join(parts: List<String>): String = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** True when the text right before the cursor is still exactly what the keyboard last typed. */
    fun canUndo(before: CharSequence?, last: String): Boolean = last.isNotEmpty() && before?.toString() == last

    /** The editor action Enter should run, or null for a plain newline. */
    fun enterAction(imeOptions: Int): Int? {
        if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        val a = imeOptions and EditorInfo.IME_MASK_ACTION
        return if (a == EditorInfo.IME_ACTION_NONE || a == EditorInfo.IME_ACTION_UNSPECIFIED) null else a
    }

    fun enterLabel(action: Int?): String = when (action) {
        EditorInfo.IME_ACTION_SEND -> "Send"
        EditorInfo.IME_ACTION_GO -> "Go"
        EditorInfo.IME_ACTION_SEARCH -> "Search"
        EditorInfo.IME_ACTION_NEXT -> "Next"
        EditorInfo.IME_ACTION_DONE -> "Done"
        EditorInfo.IME_ACTION_PREVIOUS -> "Back"
        else -> "↵"
    }
}
