package com.uni404.speechkit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPackerTest {
    private val s = "This is a short sentence."

    @Test fun shortSentencesArePackedTogether() {
        val text = (1..12).joinToString(" ") { s }
        val p = TextPacker.pack(text)
        assertTrue(p.all { it.text.length <= TextPacker.MAX })
        assertTrue("pieces should be well filled", p.dropLast(1).all { it.text.length >= TextPacker.MIN })
        assertEquals(text, p.joinToString(" ") { it.text })
    }

    @Test fun aRunOnSentenceBreaksAtClausesFirst() {
        val long = "We went to the market and bought apples, pears and a big loaf of fresh bread for the week; " +
            "and then we walked along the river for a very long time, ".repeat(6) + "until night."
        val p = TextPacker.pack(long)
        assertTrue(p.all { it.text.length <= TextPacker.MAX })
        assertTrue(p.first().text.endsWith(";"))
        assertEquals(TextPacker.PAUSE_CLAUSE, p.first().pauseMs)
    }

    @Test fun headingsAndItemsEndTheirOwnPieces() {
        val t = TextPacker.structure("# Big news\nThe **app** got _better_.\n- first thing\n- second thing\n\nNew paragraph here.")
        val p = TextPacker.pack(t)
        assertEquals("Big news", p[0].text)
        assertEquals(TextPacker.PAUSE_HEADING, p[0].pauseMs)
        assertEquals("The app got better.", p[1].text)
        assertEquals("first thing", p[2].text)
        assertEquals(TextPacker.PAUSE_ITEM, p[2].pauseMs)
        assertEquals("second thing", p[3].text)
        assertTrue(p[3].pauseMs >= TextPacker.PAUSE_ITEM)
        assertEquals("New paragraph here.", p[4].text)
    }

    @Test fun hardWrappedLinesStayOneSentence() {
        val p = TextPacker.pack("This sentence was wrapped\nby an email program.")
        assertEquals(1, p.size)
        assertEquals("This sentence was wrapped by an email program.", p[0].text)
    }

    @Test fun inlinePausesBecomeBreaks() {
        val m = InlineMarks.extract("Wait for it [pause 1.5s] there it is.")
        val p = TextPacker.pack(m.text, m.pauses)
        assertEquals(2, p.size)
        assertEquals(1500, p[0].pauseMs)
        assertEquals("there it is.", p[1].text)
    }

    @Test fun unitsAndMultipliersAreSpoken() {
        val r = TextNormalizer.normalize("64GB at 1.15x, 24/7, 120fps and 1/2 a cup", { true }, emptyMap())
        assertEquals("sixty four gigabytes at one point one five times, twenty four seven, one hundred twenty frames per second and one half a cup", r.text)
    }

    @Test fun verbatimSaysTheSymbols() {
        val r = TextNormalizer.normalize("see github.com/Uni404x64/my_app", { true }, emptyMap(), keepCaps = true, verbatim = true)
        assertTrue(r.text, r.text.contains("github dot com slash"))
        assertTrue(r.text, r.text.contains("underscore"))
    }
}
