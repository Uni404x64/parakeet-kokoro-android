package com.uni404.speechkit.engine

import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A voice of your own, built from Kokoro's: Kokoro's style vector is 256 numbers, and the
 * model reads the first 128 for timbre (who is speaking) and the last 128 for delivery
 * (pacing, pitch movement, energy). So voices can be mixed, and one voice's delivery put on
 * another's timbre.
 */
data class VoiceRecipe(
    val name: String,
    /** Voices in the mix (sid) and their weights. */
    val parts: List<Pair<Int, Float>>,
    /** Take delivery from this voice instead of the mix, or null. */
    val deliverySid: Int? = null,
    /** -1 calm to +1 animated. */
    val animate: Float = 0f,
    /** Moves the style row later (unhurried) or earlier (brisk). */
    val shift: Int = 0,
)

object VoiceStyle {
    const val HALF = 128

    /**
     * Voices measured with the most and least pitch movement on the same three test lines
     * (Kokoro v1.0 int8, spread of the pitch track in semitones, measured off the phone in
     * December 2026). Their delivery halves' difference is the Calm ↔ Animated direction:
     * adding it moved af_heart from 2.7 to 3.8 semitones and bm_george from 3.1 to 4.3;
     * taking it away brought them to 2.0 and 2.2. Heart and Bella measured calm, not lively.
     */
    val LIVELY = listOf("bm_lewis", "af_sarah", "af_kore", "bf_lily", "am_fenrir", "af_sky", "am_echo", "bm_fable")
    val FLAT = listOf("bf_emma", "af_river", "bf_isabella", "af_bella", "am_onyx", "bm_daniel", "af_heart", "am_puck")

    /**
     * Spherical blend of voices, one half of the vector at a time, so the blend keeps the
     * voices' strength instead of shrinking toward the middle (which a plain average does).
     * [row] returns a voice's 256 numbers for the current length.
     */
    fun mix(parts: List<Pair<Int, Float>>, row: (Int) -> FloatArray): FloatArray {
        val use = parts.filter { it.second > 0f }.ifEmpty { parts.take(1) }
        val out = FloatArray(2 * HALF)
        for (h in 0 until 2) {
            var acc: FloatArray? = null
            var wAcc = 0f
            for ((sid, w) in use) {
                val v = row(sid).copyOfRange(h * HALF, (h + 1) * HALF)
                acc = if (acc == null) v else slerp(acc, v, w / (wAcc + w))
                wAcc += w
            }
            acc!!.copyInto(out, h * HALF)
        }
        return out
    }

    /** Between a and b by t, along the arc; the length moves straight from |a| to |b|. */
    fun slerp(a: FloatArray, b: FloatArray, t: Float): FloatArray {
        val na = norm(a); val nb = norm(b)
        if (na < 1e-8f || nb < 1e-8f) return FloatArray(a.size) { a[it] + (b[it] - a[it]) * t }
        var dot = 0.0
        for (i in a.indices) dot += a[i] / na * (b[i] / nb).toDouble()
        val th = acos(dot.coerceIn(-1.0, 1.0))
        val mag = na + (nb - na) * t
        if (th < 1e-4) return FloatArray(a.size) { (a[it] + (b[it] - a[it]) * t) }
        val s = sin(th)
        val ka = (sin((1 - t) * th) / s).toFloat()
        val kb = (sin(t * th) / s).toFloat()
        return FloatArray(a.size) { (ka * a[it] / na + kb * b[it] / nb) * mag }
    }

    fun norm(v: FloatArray): Float = sqrt(v.sumOf { it * it.toDouble() }).toFloat()

    /**
     * The style for [recipe] at [rowIndex]: the mix's timbre, delivery from the mix or the
     * chosen voice, then the Calm ↔ Animated nudge.
     */
    fun style(recipe: VoiceRecipe, rowOf: (sid: Int) -> FloatArray, animated: (FloatArray) -> FloatArray): FloatArray {
        val m = mix(recipe.parts, rowOf)
        recipe.deliverySid?.let { rowOf(it).copyInto(m, HALF, HALF, 2 * HALF) }
        return if (recipe.animate != 0f) animated(m) else m
    }
}
