package com.uni404.speechkit.tts

import android.speech.tts.TextToSpeech
import com.uni404.speechkit.engine.TextPacker
import com.uni404.speechkit.engine.Voices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SystemVoicesTest {
    @Test fun namesRoundTrip() {
        val heart = Voices.ALL[Voices.sidOf("af_heart")!!]
        assertEquals("en-us-x-kokoro-af_heart", SystemVoices.name(heart))
        assertEquals(heart, SystemVoices.byName("en-us-x-kokoro-af_heart"))
        val emma = Voices.ALL[Voices.sidOf("bf_emma")!!]
        assertEquals("en-gb-x-kokoro-bf_emma", SystemVoices.name(emma))
        assertNull(SystemVoices.byName("en-us-x-kokoro-jf_alpha")) // not English
        assertNull(SystemVoices.byName("en-us-x-other-af_heart"))
        assertNull(SystemVoices.byName(null))
        assertTrue(SystemVoices.all().all { it.english })
        assertEquals(28, SystemVoices.all().count { it.recipe == null })
    }

    @Test fun languages() {
        assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, SystemVoices.status("eng", "USA"))
        assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, SystemVoices.status("en", "GB"))
        assertEquals(TextToSpeech.LANG_AVAILABLE, SystemVoices.status("eng", "AUS"))
        assertEquals(TextToSpeech.LANG_AVAILABLE, SystemVoices.status("eng", ""))
        assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, SystemVoices.status("fra", "FRA"))
        assertEquals("GBR", SystemVoices.normalCountry("GB"))
        assertEquals("USA", SystemVoices.normalCountry("AUS"))
    }

    @Test fun defaultVoiceFollowsPicksAndCountry() {
        val heart = Voices.sidOf("af_heart")!!
        val emma = Voices.sidOf("bf_emma")!!
        assertEquals("af_heart", SystemVoices.default(-1, heart, "USA").code)
        assertEquals("bf_emma", SystemVoices.default(emma, heart, "GBR").code)
        // the app's voice is American, so a UK request gets the best British voice
        assertEquals("bf_emma", SystemVoices.default(-1, heart, "GBR").code)
        // a Japanese app voice doesn't leak into English
        assertEquals("af_heart", SystemVoices.default(-1, Voices.sidOf("jf_alpha")!!, "USA").code)
    }

    @Test fun rate() {
        assertEquals(1f, SystemVoices.rate(100))
        assertEquals(2f, SystemVoices.rate(400))
        assertEquals(0.5f, SystemVoices.rate(10))
        assertEquals(1.5f, SystemVoices.rate(150))
        assertEquals(1f, SystemVoices.rate(0))
    }

    @Test fun pcm16LittleEndianAndClamped() {
        val b = SystemVoices.pcm16(floatArrayOf(0f, 1f, -1f, 2f, 0.5f))
        assertEquals(10, b.size)
        assertEquals(0, b[0].toInt()); assertEquals(0, b[1].toInt())
        assertEquals(0xff.toByte(), b[2]); assertEquals(0x7f.toByte(), b[3])   // 32767
        assertEquals(0x01.toByte(), b[4]); assertEquals(0x80.toByte(), b[5])   // -32767
        assertEquals(0xff.toByte(), b[6]); assertEquals(0x7f.toByte(), b[7])   // clamped
    }

    @Test fun slicesRespectMaxBuffer() {
        val s = SystemVoices.slices(10_001, 4096)
        assertEquals(listOf(0 to 4096, 4096 to 4096, 8192 to 1809), s)
        assertTrue(SystemVoices.slices(9, 3).all { it.second % 2 == 0 || it.first + it.second == 9 })
        assertEquals(emptyList<Pair<Int, Int>>(), SystemVoices.slices(0, 4096))
    }

    @Test fun piecesSplitIntoSentences() {
        val p = TextPacker.Piece("One here. He said \"Two!\" Three? And four", 600, 7)
        val s = SystemVoices.sentences(p)
        assertEquals(listOf("One here.", "He said \"Two!\"", "Three?", "And four"), s.map { it.text })
        assertEquals(listOf(TextPacker.PAUSE_SENTENCE, TextPacker.PAUSE_SENTENCE, TextPacker.PAUSE_SENTENCE, 600), s.map { it.pauseMs })
        assertTrue(s.all { it.voiceId == 7 })
        assertEquals(listOf("Dr. Smith met J. R. Tolkien, e.g. here.", "Then left."),
            SystemVoices.sentences(TextPacker.Piece("Dr. Smith met J. R. Tolkien, e.g. here. Then left.", 0)).map { it.text })
    }

    /** The manifest declares the engine the way Android looks for it. */
    @Test fun manifestDeclaresTheEngine() {
        val m = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map { File(it) }.first { it.exists() }.readText()
        listOf(
            "android.intent.action.TTS_SERVICE", "android:name=\"android.speech.tts\"", "@xml/tts_engine",
            "android.speech.tts.engine.CHECK_TTS_DATA", "android.speech.tts.engine.GET_SAMPLE_TEXT",
            "android.speech.tts.engine.INSTALL_TTS_DATA", ".TtsSettings",
        ).forEach { assertTrue(it, m.contains(it)) }
    }
}
