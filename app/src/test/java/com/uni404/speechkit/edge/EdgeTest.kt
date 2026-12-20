package com.uni404.speechkit.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EdgeTextTest {
    @Test fun spacingRules() {
        assertEquals("", EdgeText.prefix(null, "Hello"))
        assertEquals("", EdgeText.prefix(' ', "Hello"))
        assertEquals("", EdgeText.prefix('(', "Hello"))
        assertEquals(" ", EdgeText.prefix('d', "Hello"))
        assertEquals("", EdgeText.prefix('d', ", and"))
        assertEquals(" ", EdgeText.suffix('w', "Hello"))
        assertEquals("", EdgeText.suffix('.', "Hello"))
        assertEquals("One. Two.", EdgeText.join(listOf(" One. ", "", "Two.")))
        assertEquals("One. Two.", EdgeText.append("One.", " Two. "))
    }

    @Test fun previewIsTheFirstFewWords() {
        assertEquals("Hey can you grab the…", EdgeText.preview("Hey can you grab the milk on your way home"))
        assertEquals("Short one.", EdgeText.preview("  Short   one. "))
        assertEquals("", EdgeText.preview("   "))
        val long = EdgeText.preview("Supercalifragilisticexpialidocious antidisestablishmentarianism")
        assertTrue(long.endsWith("…") && long.length <= 41)
    }

    @Test fun insertsAtTheCursorWithSpacing() {
        val s = EdgeText.splice("Hello world", 5, 5, "there")
        assertEquals("Hello there world", s.text)
        assertEquals(11, s.cursor)
        assertEquals(" there", s.inserted)
    }

    @Test fun replacesASelectionAndHandlesReversedOrBadOffsets() {
        assertEquals("Hello Bob!", EdgeText.splice("Hello world!", 6, 11, "Bob").text)
        assertEquals("Hello Bob!", EdgeText.splice("Hello world!", 11, 6, "Bob").text)
        val end = EdgeText.splice("Hi", -1, -1, "there.")
        assertEquals("Hi there.", end.text)
        assertEquals(9, end.cursor)
        assertEquals("Hi", EdgeText.splice("Hi", 99, 99, "") .text)
        val empty = EdgeText.splice("", 0, 0, " Start. ")
        assertEquals("Start.", empty.text)
        assertEquals(6, empty.cursor)
    }

    @Test fun neverDeletesWhatsAlreadyThere() {
        val before = "keep this, and this"
        val s = EdgeText.splice(before, 9, 9, "please")
        assertTrue(s.text.startsWith("keep this"))
        assertTrue(s.text.endsWith(", and this"))
        assertEquals(before.length + s.inserted.length, s.text.length)
    }
}

class EdgeRouteTest {
    private val field = EdgeRoute.Target(editable = true, password = false)
    private val password = EdgeRoute.Target(editable = true, password = true)
    private val label = EdgeRoute.Target(editable = false, password = false)

    @Test fun choosesFieldOnlyForAnEditableNonPasswordBox() {
        assertEquals(EdgeRoute.Dest.FIELD, EdgeRoute(field).dest)
        assertEquals(EdgeRoute.Dest.NOTE, EdgeRoute(password).dest)
        assertEquals(EdgeRoute.Dest.NOTE, EdgeRoute(label).dest)
        assertEquals(EdgeRoute.Dest.NOTE, EdgeRoute(null).dest)
    }

    @Test fun lockedFieldTakesTextAndNoteKeepsIt() {
        val r = EdgeRoute(field)
        val typed = ArrayList<String>()
        r.commit("One.") { typed += it; true }
        r.commit("Two.") { typed += it; true }
        assertEquals(listOf("One.", "Two."), typed)
        assertFalse(r.keepNote)
        assertEquals("One. Two.", r.all)
        val n = EdgeRoute(null)
        n.commit("Note one.") { error("must not inject") }
        assertTrue(n.keepNote)
        assertEquals("Note one.", n.note)
    }

    @Test fun lostTextBoxNeverDropsText() {
        val r = EdgeRoute(field)
        r.commit("In the box.") { true }
        assertEquals(EdgeRoute.Dest.NOTE, r.commit("Box gone.") { false })
        r.commit("After.") { error("stays a note once the box is gone") }
        assertTrue(r.lostTarget)
        assertEquals("Box gone. After.", r.note)
        val thrown = EdgeRoute(field)
        thrown.commit("Crash.") { throw IllegalStateException("node recycled") }
        assertEquals("Crash.", thrown.note)
    }

    @Test fun lateFocusMovesANoteStartIntoTheNewTextBoxOnce() {
        val r = EdgeRoute(null)
        assertEquals(EdgeRoute.Dest.NOTE, r.commit("first bit") { true })
        assertEquals(null, r.lateFocus(EdgeRoute.Target(editable = true, password = true))) // never a password box
        val moved = r.lateFocus(EdgeRoute.Target(editable = true, password = false))
        assertEquals("first bit", moved)
        val got = ArrayList<String>()
        assertEquals(EdgeRoute.Dest.FIELD, r.commitMoved(moved!!) { got += it; true })
        assertEquals(EdgeRoute.Dest.FIELD, r.commit("second bit") { got += it; true })
        assertEquals(listOf("first bit", "second bit"), got)
        assertFalse(r.keepNote)
        // once only
        assertEquals(null, r.lateFocus(EdgeRoute.Target(editable = true, password = false)))
    }

    @Test fun aDictationStartedInATextBoxNeverMoves() {
        val r = EdgeRoute(EdgeRoute.Target(editable = true, password = false))
        assertEquals(null, r.lateFocus(EdgeRoute.Target(editable = true, password = false)))
    }

    @Test fun lateFocusBoxThatRefusesKeepsEverything() {
        val r = EdgeRoute(null)
        r.commit("hello") { true }
        val moved = r.lateFocus(EdgeRoute.Target(editable = true, password = false))!!
        assertEquals(EdgeRoute.Dest.NOTE, r.commitMoved(moved) { false })
        r.commit("world") { true }
        assertEquals("hello world", r.note)
    }

    @Test fun swipeBackTowardTheEdgeCloses() {
        assertTrue(EdgeSwipe.closes(100f, 10f, right = true, minPx = 64f))
        assertFalse(EdgeSwipe.closes(-100f, 10f, right = true, minPx = 64f)) // wrong way
        assertFalse(EdgeSwipe.closes(100f, 90f, right = true, minPx = 64f))  // mostly a scroll
        assertFalse(EdgeSwipe.closes(40f, 0f, right = true, minPx = 64f))    // too short
        assertTrue(EdgeSwipe.closes(-100f, 0f, right = false, minPx = 64f))
    }

    @Test fun flipNeedsAUsableBoxToGoToField() {
        val r = EdgeRoute(null)
        assertEquals(EdgeRoute.Dest.NOTE, r.flip(password))
        assertEquals(EdgeRoute.Dest.FIELD, r.flip(field))
        assertEquals(EdgeRoute.Dest.NOTE, r.flip(field))
    }
}

class EdgeManifestTest {
    private val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        .map { File(it) }.first { it.exists() }.readText()

    @Test fun voiceKeyboardIsGoneAndTheDrawerIsDeclaredSafely() {
        assertFalse(manifest.contains("android.view.InputMethod"))
        assertFalse(manifest.contains("BIND_INPUT_METHOD"))
        assertFalse(manifest.contains("VoiceIme"))
        val svc = Regex("<service[^>]*SpeechKitEdgeService[\\s\\S]*?</service>").find(manifest)!!.value
        assertTrue(svc.contains("android.permission.BIND_ACCESSIBILITY_SERVICE"))
        assertTrue(svc.contains("android.accessibilityservice.AccessibilityService"))
        assertTrue(svc.contains("@xml/edge_drawer"))
        val config = listOf("src/main/res/xml/edge_drawer.xml", "app/src/main/res/xml/edge_drawer.xml")
            .map { File(it) }.first { it.exists() }.readText()
        assertTrue(config.contains("canRetrieveWindowContent=\"true\""))
        val mic = Regex("<service[^>]*EdgeMicService[^>]*>").find(manifest)!!.value
        assertTrue(mic.contains("foregroundServiceType=\"microphone|dataSync\""))
        assertTrue(mic.contains("exported=\"false\""))
    }
}
