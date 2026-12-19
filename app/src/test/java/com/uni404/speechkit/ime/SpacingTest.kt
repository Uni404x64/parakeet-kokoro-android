package com.uni404.speechkit.ime

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpacingTest {
    @Test fun noLeadingSpaceAtStartOfFieldOrAfterWhitespace() {
        assertEquals("", Spacing.prefix(null, "Hello"))
        assertEquals("", Spacing.prefix("", "Hello"))
        assertEquals("", Spacing.prefix(" ", "Hello"))
        assertEquals("", Spacing.prefix("\n", "Hello"))
        assertEquals("", Spacing.prefix("(", "Hello"))
    }

    @Test fun oneSpaceAfterAWordButNotBeforePunctuation() {
        assertEquals(" ", Spacing.prefix("d", "Hello"))
        assertEquals(" ", Spacing.prefix(".", "Next sentence."))
        assertEquals("", Spacing.prefix("d", ", and more"))
        assertEquals("", Spacing.prefix("d", "?"))
        assertEquals("", Spacing.prefix("d", ""))
    }

    @Test fun joinAndUndo() {
        assertEquals("One. Two.", Spacing.join(listOf(" One. ", "", "Two.")))
        assertTrue(Spacing.canUndo(" hello", " hello"))
        assertFalse(Spacing.canUndo(" hellx", " hello"))
        assertFalse(Spacing.canUndo(null, ""))
    }

    @Test fun enterRunsTheFieldsActionUnlessItAsksForNewlines() {
        assertEquals(EditorInfo.IME_ACTION_SEND, Spacing.enterAction(EditorInfo.IME_ACTION_SEND))
        assertEquals("Send", Spacing.enterLabel(Spacing.enterAction(EditorInfo.IME_ACTION_SEND)))
        assertNull(Spacing.enterAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION))
        assertNull(Spacing.enterAction(EditorInfo.IME_ACTION_UNSPECIFIED))
        assertEquals("↵", Spacing.enterLabel(null))
    }

    /** Zero blast radius: the keyboard ships switched off and only Settings turns it on. */
    @Test fun keyboardServiceIsOffByDefault() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        val block = manifest.substringAfter("android:name=\".ime.SpeechKitVoiceImeService\"").substringBefore("</service>")
        assertTrue(block.contains("android:enabled=\"false\""))
        assertTrue(block.contains("android.permission.BIND_INPUT_METHOD"))
    }
}
