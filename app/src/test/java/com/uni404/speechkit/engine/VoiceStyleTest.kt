package com.uni404.speechkit.engine

import com.uni404.speechkit.data.CustomVoices
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VoiceStyleTest {
    private val rnd = Random(5)
    private fun vec() = FloatArray(256) { rnd.nextFloat() * 2 - 1 }

    @Test fun slerpKeepsStrengthWhereAnAverageShrinks() {
        val a = vec(); val b = vec()
        val s = VoiceStyle.slerp(a, b, 0.5f)
        val avg = FloatArray(256) { (a[it] + b[it]) / 2 }
        val target = (VoiceStyle.norm(a) + VoiceStyle.norm(b)) / 2
        assertEquals(target, VoiceStyle.norm(s), target * 0.01f)
        assertTrue(VoiceStyle.norm(avg) < target * 0.85f)
    }

    @Test fun slerpEndsAreTheVoicesThemselves() {
        val a = vec(); val b = vec()
        assertArrayEquals(a, VoiceStyle.slerp(a, b, 0f), 1e-4f)
        assertArrayEquals(b, VoiceStyle.slerp(a, b, 1f), 1e-4f)
    }

    @Test fun deliveryComesFromTheChosenVoiceAndTimbreFromTheMix() {
        val rows = mapOf(0 to vec(), 1 to vec(), 2 to vec())
        val r = VoiceRecipe("x", listOf(0 to 1f, 1 to 1f), deliverySid = 2)
        val s = VoiceStyle.style(r, { rows.getValue(it) }) { it }
        assertArrayEquals(rows.getValue(2).copyOfRange(128, 256), s.copyOfRange(128, 256), 0f)
        val mixTimbre = VoiceStyle.mix(r.parts) { rows.getValue(it) }.copyOfRange(0, 128)
        assertArrayEquals(mixTimbre, s.copyOfRange(0, 128), 0f)
    }

    @Test fun aOneVoiceMixIsThatVoice() {
        val v = vec()
        assertArrayEquals(v, VoiceStyle.mix(listOf(7 to 0.4f)) { v }, 0f)
    }

    @Test fun savedVoicesComeBackTheSame() {
        val r = VoiceRecipe("Duo", listOf(3 to 1f, 2 to 0.5f), deliverySid = 10, animate = 0.4f, shift = 25)
        val back = CustomVoices.parse(CustomVoices.write(listOf(Voices.of(r, 1001))))
        assertEquals(1, back.size)
        assertEquals(1001, back[0].id)
        assertEquals(r, back[0].recipe)
        assertEquals("Duo", back[0].name)
        assertTrue(back[0].english)
    }
}
