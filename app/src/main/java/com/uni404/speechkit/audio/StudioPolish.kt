package com.uni404.speechkit.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * "Studio polish": a small mastering chain for Kokoro's dry 24 kHz voice, in plain Kotlin.
 * One instance per reading, fed piece by piece, so filters and levels carry across pieces
 * without clicks or jumps:
 *  1. leveling: each piece brought toward the same loudness (within ±6 dB), smoothed
 *  2. EQ: high-pass at 75 Hz (vocoder rumble), +1.5 dB warmth at 200 Hz, +1.5 dB presence at 3.5 kHz
 *  3. de-esser: the 6.5-7.5 kHz band pulled back (up to 6 dB) only while it's sharp
 *  4. soft-knee compressor, so quiet last syllables stay clear
 *  5. peak limiter at -1 dBFS, looking ahead so nothing clips
 */
class StudioPolish(private val rate: Int) {
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var z1 = 0.0
        private var z2 = 0.0
        fun run(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private fun w0(f: Double) = 2 * PI * f / rate

    private fun highPass(f: Double, q: Double): Biquad {
        val w = w0(f); val c = cos(w); val a = sin(w) / (2 * q); val a0 = 1 + a
        return Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - a) / a0)
    }

    private fun peak(f: Double, q: Double, db: Double): Biquad {
        val w = w0(f); val c = cos(w); val a = sin(w) / (2 * q); val g = 10.0.pow(db / 40); val a0 = 1 + a / g
        return Biquad((1 + a * g) / a0, -2 * c / a0, (1 - a * g) / a0, -2 * c / a0, (1 - a / g) / a0)
    }

    private fun bandPass(f: Double, q: Double): Biquad {
        val w = w0(f); val c = cos(w); val a = sin(w) / (2 * q); val a0 = 1 + a
        return Biquad(a / a0, 0.0, -a / a0, -2 * c / a0, (1 - a) / a0)
    }

    private val hp = highPass(75.0, 0.707)
    private val warmth = peak(200.0, 1.0, 1.5)
    private val presence = peak(3500.0, 1.0, 1.5)
    private val sib = bandPass(7000.0, 1.4)

    private fun coef(ms: Double) = exp(-1.0 / (rate * ms / 1000.0))
    private val sibAtk = coef(1.0); private val sibRel = coef(40.0)
    private val compAtk = coef(5.0); private val compRel = coef(80.0)
    private val limAtk = coef(0.5); private val limRel = coef(60.0)
    private var envSib = 0.0; private var envAll = 0.0; private var envComp = 0.0
    private var limGain = 1.0
    private var lastLevel: Double? = null

    fun process(input: FloatArray): FloatArray {
        if (input.isEmpty()) return input
        val gain = levelGain(input)
        val x = DoubleArray(input.size)
        for (i in input.indices) {
            var s = input[i] * gain
            s = presence.run(warmth.run(hp.run(s)))
            // de-ess: only the part of the 7 kHz band above a third of the overall level
            val b = sib.run(s)
            envSib = follow(envSib, abs(b), sibAtk, sibRel)
            envAll = follow(envAll, abs(s), sibAtk, sibRel)
            if (envSib > 1e-4 && envSib > 0.33 * envAll) {
                val g = max(0.5, 0.33 * envAll / envSib)
                s -= (1 - g) * b
            }
            // soft-knee compressor: -20 dBFS threshold, 3:1, 6 dB knee, +2 dB makeup
            envComp = follow(envComp, abs(s), compAtk, compRel)
            val lv = 20 * log10(max(envComp, 1e-6))
            val over = lv - THRESH
            val red = when {
                over <= -KNEE / 2 -> 0.0
                over >= KNEE / 2 -> over * (1 - 1 / RATIO)
                else -> (1 - 1 / RATIO) * (over + KNEE / 2).pow(2) / (2 * KNEE)
            }
            x[i] = s * 10.0.pow((MAKEUP - red) / 20)
        }
        return limit(x)
    }

    /** Loudness of the voiced part of a piece, brought toward -20 dBFS and smoothed with the last piece. */
    private fun levelGain(a: FloatArray): Double {
        val win = rate / 50
        var sum = 0.0; var n = 0
        var i = 0
        while (i + win <= a.size) {
            var e = 0.0
            for (k in i until i + win) e += a[k] * a[k].toDouble()
            e /= win
            if (e > GATE * GATE) { sum += e; n++ }
            i += win
        }
        if (n == 0) return lastLevel?.let { 10.0.pow(it / 20) } ?: 1.0
        val rmsDb = 10 * log10(sum / n)
        var g = (TARGET - rmsDb).coerceIn(-6.0, 6.0)
        lastLevel?.let { g = 0.5 * it + 0.5 * g }
        lastLevel = g
        return 10.0.pow(g / 20)
    }

    private fun limit(x: DoubleArray): FloatArray {
        val look = rate / 500 // 2 ms
        val need = DoubleArray(x.size) { i -> val p = abs(x[i]); if (p > CEIL) CEIL / p else 1.0 }
        // the lowest gain any sample in the next 2 ms needs, so the gain is down before the peak
        val ahead = DoubleArray(x.size)
        val dq = ArrayDeque<Int>()
        for (i in x.indices.reversed()) {
            while (dq.isNotEmpty() && dq.first() > i + look) dq.removeFirst()
            while (dq.isNotEmpty() && need[dq.last()] >= need[i]) dq.removeLast()
            dq.addLast(i)
            ahead[i] = need[dq.first()]
        }
        val out = FloatArray(x.size)
        for (i in x.indices) {
            val t = ahead[i]
            // down within about half a millisecond, back up over 60 ms
            limGain = if (t < limGain) t + (limGain - t) * limAtk else t + (limGain - t) * limRel
            out[i] = (x[i] * limGain).coerceIn(-CEIL, CEIL).toFloat()
        }
        return out
    }

    private fun follow(env: Double, v: Double, atk: Double, rel: Double) =
        if (v > env) v + (env - v) * atk else v + (env - v) * rel

    companion object {
        private const val TARGET = -20.0
        private const val GATE = 0.0056 // -45 dBFS
        private const val THRESH = -20.0
        private const val RATIO = 3.0
        private const val KNEE = 6.0
        private const val MAKEUP = 2.0
        private const val CEIL = 0.891 // -1 dBFS

        /** RMS of [a] in dBFS, for tests and the leveling check. */
        fun rmsDb(a: FloatArray): Double = 10 * log10(max(a.sumOf { it * it.toDouble() } / max(1, a.size), 1e-12))
        fun peak(a: FloatArray): Float = a.maxOfOrNull { abs(it) } ?: 0f
    }
}
