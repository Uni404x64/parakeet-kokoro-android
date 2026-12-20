package com.uni404.speechkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StudioPolishTest {
    private val rate = 24000
    private fun voice(sec: Float, amp: Float) = FloatArray((sec * rate).toInt()) { i ->
        amp * (0.6f + 0.4f * sin(2 * PI * 3 * i / rate).toFloat()) * sin(2 * PI * 220 * i / rate).toFloat()
    }

    @Test fun neverGoesAboveMinusOneDbfs() {
        val p = StudioPolish(rate)
        val out = p.process(voice(1f, 1.4f))
        assertTrue(StudioPolish.peak(out) <= 0.892f)
    }

    @Test fun quietAndLoudPiecesEndUpCloser() {
        val p = StudioPolish(rate)
        val quiet = p.process(voice(1f, 0.05f))
        val loud = p.process(voice(1f, 0.6f))
        val before = 20 * kotlin.math.log10(0.6 / 0.05)
        val after = abs(StudioPolish.rmsDb(loud) - StudioPolish.rmsDb(quiet))
        assertTrue("gap $after dB should be well under $before dB", after < before / 2)
    }

    @Test fun removesRumbleBelow75Hz() {
        val p = StudioPolish(rate)
        val hum = FloatArray(rate) { i -> 0.2f * sin(2 * PI * 30 * i / rate).toFloat() } + voice(1f, 0.2f)
        val out = p.process(hum)
        // the 30 Hz half, measured after the filter settles, is mostly gone
        val head = out.copyOfRange(rate / 2, rate)
        assertTrue(StudioPolish.rmsDb(head) < StudioPolish.rmsDb(voice(1f, 0.2f)) - 6)
    }

    @Test fun trimCutsKokorosPaddingButKeepsSpeech() {
        val pad = FloatArray(rate / 4)
        val speech = voice(0.5f, 0.3f)
        val a = pad + speech + pad
        val t = Seams.trim(a, rate, padLead = pad.size, padTail = pad.size)
        assertTrue(t.size < a.size - rate / 3)
        assertTrue(t.size >= speech.size)
        assertEquals(0f, t.first(), 1e-4f)
    }

    @Test fun roomToneIsFaint() {
        val g = Seams.pause(500, rate, roomTone = true, rnd = kotlin.random.Random(3))
        assertEquals(rate / 2, g.size)
        val db = StudioPolish.rmsDb(g)
        assertTrue("room tone at $db dBFS", db < -55 && db > -70)
        assertTrue(Seams.pause(300, rate, roomTone = false).all { it == 0f })
    }
}
