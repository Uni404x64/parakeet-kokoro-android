package com.uni404.speechkit.edge

/**
 * Where one dictation's text goes, decided when it starts and then locked, so tapping into
 * another app mid-note never moves the note there.
 *
 * - FIELD: the focused, editable, non-password text box; text goes in at pauses or at stop.
 * - NOTE: no usable text box; the text is kept and saved to History when it stops.
 * If the text box goes away before text gets in, nothing is dropped: that text and everything
 * after it becomes a note (the clipboard).
 *
 * Late focus: a dictation that started with no text box can still land in one. If you tap into
 * a normal text box (in any app) before you stop, the words go there instead of the clipboard,
 * once ([lateFocus]). One that started in a text box stays locked to it.
 */
class EdgeRoute(focused: Target?) {
    enum class Dest { FIELD, NOTE }

    /** What we know about a text box: can it take text, and is it a password box. */
    data class Target(val editable: Boolean, val password: Boolean)

    var dest: Dest = choose(focused); private set
    /** It started in a text box, so it never moves to another one. */
    val startedInField = dest == Dest.FIELD
    private var retargeted = false
    /** The text box went away (or refused text) mid-dictation; the pill shows Copy. */
    var lostTarget = false; private set
    /** Everything that went to the note (including text a lost text box couldn't take). */
    var note = ""; private set
    /** Everything heard, wherever it went. */
    var all = ""; private set

    /** Flip with the badge. Going to FIELD needs a usable text box focused right now. */
    fun flip(focusedNow: Target?): Dest {
        dest = if (dest == Dest.FIELD) Dest.NOTE else if (usable(focusedNow)) Dest.FIELD else Dest.NOTE
        return dest
    }

    /**
     * One finished piece of text. [inject] puts it in the locked text box and says whether
     * that worked. Returns where it ended up.
     */
    fun commit(text: String, inject: (String) -> Boolean): Dest {
        val t = text.trim()
        if (t.isEmpty()) return dest
        all = EdgeText.append(all, t)
        if (dest == Dest.FIELD) {
            val ok = runCatching { inject(t) }.getOrDefault(false)
            if (ok) return Dest.FIELD
            lostTarget = true
            dest = Dest.NOTE
        }
        note = EdgeText.append(note, t)
        return Dest.NOTE
    }

    /**
     * Started with no text box, and [focusedNow] is a usable one: from now on the words go
     * there. Returns what was heard so far (to put in first with [commitMoved]), or null if
     * nothing changes. Happens at most once.
     */
    fun lateFocus(focusedNow: Target?): String? {
        if (startedInField || retargeted || lostTarget || dest == Dest.FIELD || !usable(focusedNow)) return null
        retargeted = true
        dest = Dest.FIELD
        val moved = note
        note = ""
        return moved
    }

    /** Puts what [lateFocus] moved into the new text box; if it won't take it, it's a note again. */
    fun commitMoved(text: String, inject: (String) -> Boolean): Dest {
        if (text.isBlank()) return dest
        if (runCatching { inject(text) }.getOrDefault(false)) return Dest.FIELD
        lostTarget = true
        dest = Dest.NOTE
        note = EdgeText.append(text, note)
        return Dest.NOTE
    }

    /** At stop: should the note be saved and the Copy strip shown. */
    val keepNote: Boolean get() = note.isNotBlank()

    companion object {
        fun usable(t: Target?): Boolean = t != null && t.editable && !t.password
        fun choose(t: Target?): Dest = if (usable(t)) Dest.FIELD else Dest.NOTE
    }
}
