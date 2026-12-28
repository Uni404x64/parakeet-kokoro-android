package com.uni404.speechkit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HistoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun files(): Triple<File, File, History> {
        val f = File(tmp.root, "history.json")
        return Triple(f, File(f.path + ".bak"), History(f))
    }

    @Test fun corruptMainFallsBackToBakAndRestoresIt() {
        val (f, bak, h) = files()
        h.add("live", "one", "first text")
        h.add("live", "two", "second text") // the first state is now the .bak
        assertTrue(bak.exists())
        f.writeText("[{\"id\":1,\"time\":") // truncated mid-write
        val items = History(f).all()
        assertEquals(listOf("one"), items.map { it.title })
        // the main file is restored from the backup and reads fine again
        assertEquals(listOf("one"), History(f).all().map { it.title })
    }

    @Test fun missingMainFallsBackToBak() {
        val (f, bak, h) = files()
        h.add("file", "a", "x")
        h.add("file", "b", "y")
        f.delete()
        assertEquals(listOf("a"), History(f).all().map { it.title })
        assertTrue(bak.exists())
    }

    @Test fun unreadableHistoryIsSetAsideNotOverwritten() {
        val (f, _, _) = files()
        f.writeText("not json at all")
        val h = History(f)
        assertTrue(h.all().isEmpty())
        h.add("speak", "new", "after the damage")
        val damaged = tmp.root.listFiles()!!.filter { it.name.startsWith("history.json.damaged-") }
        assertEquals(1, damaged.size)
        assertEquals("not json at all", damaged[0].readText())
        assertEquals(listOf("new"), History(f).all().map { it.title })
    }

    @Test fun idsStayUniqueAndOldEntriesStillLoad() {
        val (f, _, _) = files()
        // an entry written by an older build: id == time in ms
        f.writeText("[{\"id\":4102444800000,\"time\":4102444800000,\"kind\":\"live\",\"title\":\"old\",\"text\":\"kept\"}]")
        val h = History(f)
        repeat(50) { h.add("live", "n$it", "text $it") }
        val items = h.all()
        assertEquals(51, items.size)
        assertEquals(51, items.map { it.id }.toSet().size)
        assertTrue(items.any { it.title == "old" && it.text == "kept" })
        // new ids are above every existing one, even one from the future
        assertTrue(items.filter { it.title != "old" }.all { it.id > 4102444800000 })
    }

    @Test fun putUpdatesInPlace() {
        val (f, _, h) = files()
        val a = h.put(null, "live", "Dictation", "hello")!!
        h.add("file", "other", "z")
        val b = h.put(a.id, "live", "Dictation", "hello world")!!
        assertEquals(a.id, b.id)
        val items = History(f).all()
        assertEquals(2, items.size)
        assertEquals("hello world", items.first { it.id == a.id }.text)
    }

    @Test fun deletedTextIsInNeitherFile() {
        val (f, bak, h) = files()
        h.add("live", "keep", "kept words")
        val gone = h.add("live", "secret", "words to forget")!!
        h.delete(gone.id)
        assertTrue(!f.readText().contains("words to forget"))
        assertTrue(!bak.readText().contains("words to forget"))
        assertEquals(listOf("keep"), History(f).all().map { it.title })
        // a damaged main file falls back to a backup that doesn't bring it back
        f.writeText("[{\"id\":1,")
        assertEquals(listOf("keep"), History(f).all().map { it.title })
    }

    @Test fun clearAllLeavesOnlyPinnedAnywhere() {
        val (f, bak, h) = files()
        val pin = h.add("live", "pinned", "pinned words")!!
        h.setPinned(pin.id, true)
        h.add("live", "a", "first gone")
        h.add("live", "b", "second gone")
        java.io.File(f.path + ".damaged-123").writeText("old damaged first gone")
        h.clear()
        listOf(f, bak).forEach { assertTrue(!it.readText().contains("gone")) }
        assertTrue(tmp.root.listFiles()!!.none { it.name.contains(".damaged-") })
        assertEquals(listOf("pinned"), History(f).all().map { it.title })
        f.delete()
        assertEquals(listOf("pinned"), History(f).all().map { it.title })
    }
}
