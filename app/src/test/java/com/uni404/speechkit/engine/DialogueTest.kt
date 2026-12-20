package com.uni404.speechkit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DialogueTest {
    private val emma = Voices.byName("Emma")!!
    private val adam = Voices.byName("adam")!!
    private fun pieces(text: String, quote: Voice? = null): List<TextPacker.Piece> {
        val d = Dialogue.mark(text, Voices::byName, quote)
        return TextPacker.pack(d.text, voices = d.voices)
    }

    @Test fun namesFindEnglishVoicesFirst() {
        assertEquals("bf_emma", emma.code)
        assertEquals("af_heart", Voices.byName("af_heart")!!.code)
        assertNull(Voices.byName("Nobody"))
    }

    @Test fun tagsSwitchVoiceAndCloseBack() {
        val p = pieces("Hello. [emma]Hi there, I'm Emma.[/emma] Back to me.")
        assertEquals(listOf(null, emma.id, null), p.map { it.voiceId })
        assertEquals("Hi there, I'm Emma.", p[1].text)
    }

    @Test fun scriptLinesUseTheNamedVoice() {
        val p = pieces("Emma: Where were you?\nAdam: Out.\nThe end.")
        assertEquals(listOf(emma.id, adam.id, null), p.map { it.voiceId })
        assertEquals("Where were you?", p[0].text)
    }

    @Test fun quotesGoToTheSecondVoiceThenBack() {
        val p = pieces("She said \"I'm leaving now\" and walked out.", quote = emma)
        assertEquals(listOf(null, emma.id, null), p.map { it.voiceId })
        assertEquals(TextPacker.PAUSE_VOICE, p[0].pauseMs)
    }

    @Test fun aColonAfterAnOrdinaryWordIsNotDialogue() {
        val p = pieces("Note: this stays in my voice.")
        assertEquals(1, p.size)
        assertNull(p[0].voiceId)
    }

    @Test fun bestGradedVoicesComeFirst() {
        assertEquals("af_heart", Voices.BY_LANGUAGE.getValue("American English").first().code)
        assertEquals("bf_emma", Voices.BY_LANGUAGE.getValue("British English").first().code)
    }
}
