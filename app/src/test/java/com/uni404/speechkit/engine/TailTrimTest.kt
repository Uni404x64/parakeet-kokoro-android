package com.uni404.speechkit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class TailTrimTest {
    private val rate = 16000
    private val rnd = Random(7)

    private fun speech(sec: Float, amp: Float = 0.3f) = FloatArray((sec * rate).toInt()) { i ->
        // a voiced tone with a slow syllable-like wobble, never fully silent
        amp * (0.6f + 0.4f * sin(2 * PI * 4 * i / rate).toFloat()) * sin(2 * PI * 180 * i / rate).toFloat()
    }
    private fun noise(sec: Float, amp: Float = 0.002f) = FloatArray((sec * rate).toInt()) { (rnd.nextFloat() * 2 - 1) * amp }
    private fun tap(ms: Int = 40) = FloatArray(ms * rate / 1000) { i -> 0.8f * sin(2 * PI * 900 * i / rate).toFloat() * (1f - i / (ms * rate / 1000f)) }

    @Test fun trailingNoiseAndStopTapAreCut() {
        val s = speech(1.0f)
        val x = s + noise(0.6f) + tap()
        val keep = TailTrim.keep(x)
        // Speech plus at most the 150 ms margin (and one frame of rounding), never the tap.
        assertTrue("kept $keep", keep >= s.size && keep <= s.size + TailTrim.MARGIN + TailTrim.FRAME)
    }

    @Test fun noiseAndTapAloneAreNotRead() {
        assertEquals(0, TailTrim.keep(noise(0.8f) + tap()))
        assertEquals(0, TailTrim.keep(noise(0.8f)))
    }

    @Test fun speechRightUpToTheEndIsKept() {
        val x = noise(0.3f) + speech(1.2f)
        assertEquals(x.size, TailTrim.keep(x))
    }

    @Test fun quieterLastWordIsKept() {
        // A last word at a quarter of the volume, after a short pause, is still speech.
        val s = speech(1.0f) + noise(0.15f) + speech(0.35f, amp = 0.075f)
        val x = s + noise(0.4f)
        assertTrue(TailTrim.keep(x) >= s.size)
    }
}
