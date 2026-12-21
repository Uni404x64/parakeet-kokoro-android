package com.uni404.speechkit.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WatchControlsTest {
    @Test fun speedStepsThroughAndWraps() {
        var s = 1f
        val seen = mutableListOf<Float>()
        repeat(WATCH_SPEEDS.size) { s = nextSpeed(s); seen += s }
        assertEquals(listOf(1.25f, 1.5f, 2f, 0.5f, 0.75f, 1f), seen)
        assertEquals(1f, nextSpeed(3.3f))
    }

    @Test fun speedLabels() {
        assertEquals("1×", speedLabel(1f))
        assertEquals("2×", speedLabel(2f))
        assertEquals("1.25×", speedLabel(1.25f))
        assertEquals("0.5×", speedLabel(0.5f))
    }

    @Test fun doubleTapThirds() {
        assertEquals(-1, tapZone(10f, 900f))
        assertEquals(0, tapZone(450f, 900f))
        assertEquals(1, tapZone(890f, 900f))
        assertEquals(0, tapZone(5f, 0f))
    }

    /** Watch mode and the editor never hold the player's picture at the same time (a second
     *  surface left the editor black after Watch mode closed). */
    @Test fun editorLetsGoOfTheSurfaceWhileWatching() {
        val clip = listOf("src/main/java/com/uni404/speechkit/ui/ClipScreen.kt", "app/src/main/java/com/uni404/speechkit/ui/ClipScreen.kt")
            .map { File(it) }.first { it.exists() }.readText()
        assertTrue(clip.contains("if (!vm.clipWatching) ContentFrame("))
        // The screen turning off no longer pauses playback.
        assertTrue(!clip.contains("Lifecycle.Event.ON_PAUSE"))
    }
}
