package com.uni404.speechkit.audio

import kotlinx.coroutines.delay

/** The mic gave errors and reopening it didn't help. What was heard before is kept. */
class MicStoppedException(code: Int) : java.io.IOException("the mic stopped (read $code)")

/**
 * The one place both mic loops (Text's live mic and Edge Dictation) judge AudioRecord.read().
 * Only a negative result is an error. Zero is not: a phone call or another app can make the
 * mic hand back nothing for a while, and the session must stay open, so repeated zeros just
 * wait [ZERO_WAIT_MS] instead of spinning a core. A negative result reopens the mic once
 * (through [reopen], which uses MicSetup); a second one, or a reopen that fails, throws
 * [MicStoppedException] so the caller can stop cleanly.
 */
class MicReads(private val reopen: suspend () -> Boolean) {
    private var zeros = 0
    private var reopened = false

    /** Samples read (more than 0), or 0 meaning "nothing this time, read again". */
    suspend fun read(read: () -> Int): Int {
        val n = read()
        if (n > 0) { zeros = 0; return n }
        if (n == 0) {
            if (++zeros > 1) delay(ZERO_WAIT_MS)
            return 0
        }
        if (reopened) throw MicStoppedException(n)
        reopened = true
        zeros = 0
        val ok = try { reopen() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { false }
        if (!ok) throw MicStoppedException(n)
        return 0
    }

    companion object {
        const val ZERO_WAIT_MS = 20L
        const val STOPPED = "The mic stopped. What it heard is kept."
    }
}
