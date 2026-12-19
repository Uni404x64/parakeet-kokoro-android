package com.uni404.speechkit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HistoryPinTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun pinSurvivesReloadAndOldFilesReadUnpinned() {
        val f = File(tmp.root, "history.json")
        // A file from before pins existed.
        f.writeText("[{\"id\":5,\"time\":5,\"kind\":\"live\",\"title\":\"old\",\"text\":\"old text\"}]")
        val h = History(f)
        assertFalse(h.all().single().pinned)
        h.setPinned(5, true)
        assertTrue(History(f).all().single().pinned)
        // Unpinned entries are written exactly as before (no "pinned" key).
        h.add("edge", "new", "new text")
        assertEquals(1, Regex("\"pinned\"").findAll(f.readText()).count())
        h.setPinned(5, false)
        assertFalse(f.readText().contains("pinned"))
    }

    @Test fun capKeepsPinnedAndNewestOthers() {
        val f = File(tmp.root, "history.json")
        val h = History(f)
        val first = h.add("live", "a", "a")!!
        h.setPinned(first.id, true)
        repeat(5) { h.add("live", "n$it", "text $it") }
        h.cap = 2
        h.add("live", "last", "last")
        val titles = History(f).all().map { it.title }
        assertEquals(listOf("last", "n4", "a"), titles)
    }

    @Test fun noLimitByDefaultAndClearKeepsPinned() {
        val f = File(tmp.root, "history.json")
        val h = History(f)
        repeat(600) { h.add("live", "t$it", "x") }
        assertEquals(600, h.all().size) // the old 500 cap is gone unless a limit is set
        h.setPinned(h.all().last().id, true)
        h.clear()
        assertEquals(listOf("t0"), h.all().map { it.title })
    }

    @Test fun damagedFileStillRecoversWithPins() {
        val f = File(tmp.root, "history.json")
        val h = History(f)
        val a = h.add("live", "a", "a")!!
        h.setPinned(a.id, true) // the unpinned state is now the .bak
        h.add("live", "b", "b")  // the pinned state is now the .bak
        f.writeText("[{\"id\":") // crash mid-write
        val items = History(f).all()
        assertEquals(listOf("a"), items.map { it.title })
        assertTrue(items.single().pinned)
    }
}
