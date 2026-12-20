package com.uni404.speechkit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTimelineTest {
    @Test fun wordTimesComeFromPhonemeFrames() {
        val t = SpeechTimeline(24000)
        // "hi yo." -> phonemes "hI jO." ; words: hi(0) yo(1) .(2)
        val owner = intArrayOf(0, 0, -1, 1, 1, 2)
        val src = intArrayOf(0, 1, 2, 3, 4, 5)
        // pad 4 frames, h2 I4, space1, j2 O4, .3, pad 5
        val frames = longArrayOf(4, 2, 4, 1, 2, 4, 3, 5)
        t.addPass(listOf("hi", "yo", "."), owner, 0, src, frames, trimmed = 4 * 600, at = 0)
        val w = t.words()
        assertEquals(2, w.size)
        assertEquals("hi", w[0].text); assertEquals(0, w[0].startMs); assertEquals(150, w[0].endMs)
        assertEquals("yo.", w[1].text); assertEquals(175, w[1].startMs); assertEquals(400, w[1].endMs)
    }

    @Test fun laterPassesStartWhereTheAudioIs() {
        val t = SpeechTimeline(24000)
        t.advance(48000) // two seconds already played
        t.addPass(listOf("ok"), intArrayOf(0, 0), 0, intArrayOf(0, 1), longArrayOf(0, 4, 4, 0), trimmed = 0, at = t.samples)
        assertEquals(2000, t.words()[0].startMs)
        assertEquals(2200, t.words()[0].endMs)
    }

    @Test fun srtCuesAreNumberedTimedAndShort() {
        val words = (0 until 20).map { SpeechTimeline.TimedWord("word$it", it * 300, it * 300 + 250, it / 10) }
        val srt = SpeechTimeline.srt(words)
        assertTrue(srt.startsWith("1\n00:00:00,000 --> "))
        val lines = srt.trim().split("\n\n").map { it.lines()[2] }
        assertTrue(lines.all { it.length <= 42 })
        // a sentence change always starts a new cue
        assertTrue(lines.none { it.contains("word9 word10") })
        assertEquals("00:01:02,345", SpeechTimeline.stamp(62345))
    }
}
