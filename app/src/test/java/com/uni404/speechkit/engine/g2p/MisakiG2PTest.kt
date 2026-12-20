package com.uni404.speechkit.engine.g2p

import com.uni404.speechkit.engine.InlineMarks
import com.uni404.speechkit.engine.KokoroPhonemes
import com.uni404.speechkit.engine.TextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The natural reader's front end. Uses the real Misaki dictionaries and tagger that CI builds
 * into assets/g2p (scripts/fetch-tts-deps.sh); skipped where they haven't been built.
 */
class MisakiG2PTest {
    companion object {
        private val dir = File("src/main/assets/g2p")
        private val assets = G2pAssets { n -> File(dir, n).takeIf { it.exists() }?.inputStream() }
        private val us by lazy { assets.g2p(false)!! }
    }

    private fun need() = assumeTrue("g2p assets not built", File(dir, "tagger.bin").exists())

    /** Phonemes for [word] where it appears in [sentence]. */
    private fun word(sentence: String, word: String, g: MisakiG2P = us): String =
        g.phonemize(sentence).words.first { it.text.equals(word, ignoreCase = true) }.phonemes

    @Test fun readPastAndPresent() {
        need()
        assertEquals("ɹˈɛd", word("I read the book yesterday.", "read"))
        assertEquals("ɹˈid", word("I like to read.", "read"))
    }

    @Test fun recordNounAndVerb() {
        need()
        val s = "Please record the record."
        val ws = us.phonemize(s).words.filter { it.text == "record" }
        assertEquals("ɹəkˈɔɹd", ws[0].phonemes)
        assertEquals("ɹˈɛkəɹd", ws[1].phonemes)
    }

    @Test fun liveAndCloseFollowTheGrammar() {
        need()
        assertEquals("lˈIv", word("We watched the live show.", "live"))
        assertEquals("lˈɪv", word("They live nearby.", "live"))
        assertEquals("klˈOz", word("Close the door.", "close"))
    }

    @Test fun commandsThatOpenASentenceAreVerbs() {
        need()
        assertEquals("ɹəkˈɔɹd", word("Record your voice.", "record"))
        assertEquals("ɹˈɛkəɹd", word("The record is old.", "record"))
    }

    @Test fun theBeforeAVowelSound() {
        need()
        assertEquals("ði", word("the apple", "the"))
        assertEquals("ðə", word("the hat", "the"))
    }

    @Test fun usedToIsUst() {
        need()
        assertEquals("jˈust", word("We used to go there.", "used"))
    }

    @Test fun britishVoicesGetBritishPhonemes() {
        need()
        val gb = assets.g2p(true)!!
        assertNotEquals(word("I want water.", "water", gb), word("I want water.", "water", assets.g2p(false)!!))
    }

    @Test fun acronymsAreSpelledWithOneMainStress() {
        need()
        assertEquals("ˌɛnpˌijˈu", word("The NPU is fast.", "NPU"))
    }

    @Test fun unknownWordsAreBuiltFromParts() {
        need()
        val w = us.phonemize("The downloader works.").words.first { it.text == "downloader" }
        assertTrue(w.phonemes.startsWith("dˈWnlˌOd"))
        assertEquals(2, w.rating)
        assertTrue(us.knows("downloader"))
    }

    @Test fun inlinePhonemesWin() {
        need()
        val m = InlineMarks.extract("Say [Uni](/jˈuni/) now.")
        val r = TextNormalizer.normalize(m.text, { it in m.overrides || us.knows(it) }, emptyMap(), keepCaps = true)
        val ps = us.phonemize(r.text, m.overrides).phonemes
        assertTrue(ps, ps.contains("jˈuni"))
    }

    @Test fun onlyKokoroSymbolsComeOut() {
        need()
        val vocab = ";:,.!?—…\"“”() ̃ʣʥʦʨᵝꭧAIOQSTWYᵊabcdefhijklmnopqrstuvwxyzɑɐɒæβɔɕçɖðʤəɚɛɜɟɡɥɨɪʝɯɰŋɳɲɴøɸθœɹɾɻʁɽʂʃʈʧʊʋʌɣɤχʎʒʔˈˌːʰʲ↓→↗↘ᵻ"
        val ps = us.phonemize("Hello there! It's 9:30, and the café's Wi-Fi works; doesn't it?").phonemes
        assertTrue(ps.filter { it !in vocab }.toString(), ps.all { it in vocab })
    }

    @Test fun longPhonemeStringsSplitAtSentenceEnds() {
        val ps = (1..40).joinToString(" ") { "hˈɛlO wˈɜɹld." }
        val parts = KokoroPhonemes.split(ps, 100)
        assertTrue(parts.all { it.length <= 100 })
        assertTrue(parts.dropLast(1).all { it.endsWith(".") })
        assertEquals(ps.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test fun taggerMatchesNltkOnASentence() {
        need()
        val t = PosTagger(File(dir, "tagger.bin").inputStream())
        assertEquals(listOf("PRP", "VBP", "DT", "NN", "."), t.tag(listOf("I", "read", "the", "book", ".")))
    }
}
