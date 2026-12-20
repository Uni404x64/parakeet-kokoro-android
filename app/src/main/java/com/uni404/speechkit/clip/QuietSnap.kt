package com.uni404.speechkit.clip

import kotlin.math.pow

/**
 * Snap a trim handle to a clean cut: when it's let go within [WINDOW_MS] of a quiet spot (the
 * same level the HUD calls "Silence here · clean cut"), it moves to the quietest spot nearby.
 * Pure, so it can be unit tested. [env] is the source's loudness, one peak per [stepMs] slice.
 */
object QuietSnap {
    const val WINDOW_MS = 150L
    /** −42 dB, Telemetry.SILENCE_DB, as a linear peak. */
    val SILENCE: Float = 10f.pow(-42f / 20f)

    /** Where to move a handle let go at [ms], or null to leave it where it is. */
    fun snap(env: FloatArray, stepMs: Int, ms: Long, durMs: Long, windowMs: Long = WINDOW_MS): Long? {
        if (env.isEmpty() || stepMs <= 0) return null
        val at = (ms / stepMs).toInt()
        if (at !in env.indices) return null
        if (env[at] < SILENCE) return null // already on a quiet spot: leave it exactly where it is
        val reach = (windowMs / stepMs).toInt().coerceAtLeast(1)
        var best = -1
        for (i in (at - reach).coerceAtLeast(0)..(at + reach).coerceAtMost(env.size - 1)) {
            if (env[i] >= SILENCE) continue
            // Quietest wins; on a tie, the one closest to where the finger let go.
            if (best < 0 || env[i] < env[best] || (env[i] == env[best] && kotlin.math.abs(i - at) < kotlin.math.abs(best - at))) best = i
        }
        if (best < 0) return null
        return (best.toLong() * stepMs + stepMs / 2).coerceIn(0L, durMs)
    }
}
