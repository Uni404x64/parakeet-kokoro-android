package com.uni404.speechkit.jobs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class YtProgressTest {
    // Output of the download options for a video + audio (DASH) pick, as yt-dlp prints it.
    private val dash = listOf(
        "TITLE=How Wi-Fi authentication works",
        "FORMAT=137+140",
        "SIZE=NA",
        "SIZES=[104857600, 5242880]",
        "[download]   0.0% of  100.00MiB at  Unknown B/s ETA Unknown",
        "[download]  50.0% of  100.00MiB at    5.00MiB/s ETA 00:10",
        "[download] 100.0% of  100.00MiB at    5.00MiB/s ETA 00:00",
        "[download] 100% of  100.00MiB in 00:00:20 at 5.00MiB/s",
        "[download]   0.0% of    5.00MiB at  Unknown B/s ETA Unknown",
        "[download]  50.0% of    5.00MiB at    5.00MiB/s ETA 00:01",
        "[download] 100% of    5.00MiB in 00:00:01 at 5.00MiB/s",
    )

    @Test fun titleAndSizesArriveBeforeTheDownload() {
        val p = YtProgress()
        assertTrue(p.feed(dash[0]))
        assertEquals("How Wi-Fi authentication works", p.title)
        dash.subList(1, 4).forEach { p.feed(it) }
        assertEquals(2, p.streams)
        assertTrue(p.sizeKnownOrNa)
        assertEquals(104857600L + 5242880L, p.sizeBytes)
    }

    @Test fun videoThenAudioIsOneOverallFigureEndingInPost() {
        val p = YtProgress()
        val seen = dash.map { p.feed(it); p.fraction }
        assertEquals(0.425f, seen[5], 0.001f)
        assertEquals(0.85f, seen[7], 0.001f)
        assertEquals(0.85f, seen[8], 0.001f) // audio starting over never moves the bar back
        assertEquals(0.90f, seen[9], 0.001f)
        assertEquals(0.95f, seen[10], 0.001f)
        assertEquals(YtProgress.Phase.POST, p.phase)
    }

    @Test fun singleStreamWithoutSizeFallsBackCleanly() {
        val p = YtProgress()
        listOf("TITLE=NA", "FORMAT=18", "SIZE=NA", "SIZES=[]").forEach { p.feed(it) }
        assertNull(p.title)
        assertNull(p.sizeBytes)
        assertTrue(p.sizeKnownOrNa)
        p.feed("[download]  40.0% of 10.00MiB at 1.00MiB/s ETA 00:06")
        assertEquals(0.38f, p.fraction, 0.001f)
        assertEquals(YtProgress.Phase.DOWNLOAD, p.phase)
        p.feed("[download] 100% of 10.00MiB in 00:00:10 at 1.00MiB/s")
        assertEquals(YtProgress.Phase.POST, p.phase)
    }

    @Test fun severalSizeLinesAreSummed() {
        val p = YtProgress()
        listOf("SIZE=1000", "SIZE=NA", "SIZE=2500").forEach { p.feed(it) }
        assertEquals(3500L, p.sizeBytes)
        // Per-stream sizes win over the top-level figure when both are there.
        p.feed("SIZES=[null, 400]")
        assertEquals(400L, p.sizeBytes)
    }

    @Test fun otherLinesChangeNothing() {
        val p = YtProgress()
        assertFalse(p.feed("WARNING: [youtube] something"))
        assertFalse(p.feed("FILE=/x/y.mp4"))
        assertEquals(-1f, p.fraction, 0f)
    }
}

class WatchdogTest {
    private val start = 1_000_000L

    @Test fun downloadSilenceIsTwoMinutes() {
        assertNull(Watchdog.verdict(start + 119_000, start, start, YtProgress.Phase.DOWNLOAD, downloading = true))
        assertNotNull(Watchdog.verdict(start + 121_000, start, start, YtProgress.Phase.DOWNLOAD, downloading = true))
    }

    @Test fun mergingGetsFiveMinutes() {
        assertNull(Watchdog.verdict(start + 200_000, start, start, YtProgress.Phase.POST, downloading = true))
        assertNotNull(Watchdog.verdict(start + 301_000, start, start, YtProgress.Phase.POST, downloading = true))
        // Transcribing or converting (not downloading) also gets five minutes.
        assertNull(Watchdog.verdict(start + 200_000, start, start, YtProgress.Phase.DOWNLOAD, downloading = false))
    }

    @Test fun threeHourCapEvenWhenBusy() {
        val now = start + Watchdog.HARD_CAP_MS + 1
        assertNotNull(Watchdog.verdict(now, start, now, YtProgress.Phase.DOWNLOAD, downloading = true))
    }

    @Test fun spaceNeeded() {
        assertEquals(3_000L, Watchdog.spaceNeeded(1_000L))
        assertEquals(2L * 1024 * 1024 * 1024, Watchdog.spaceNeeded(null))
    }
}

class JobMarkersTest {
    @Test fun leftOverMarkersAreFoundWithTheirLatestTitle() {
        val root = Files.createTempDirectory("jobs").toFile()
        JobMarkers.write(File(root, "1"), 1L, "VIDEO", "YouTube video", "https://youtu.be/x")
        JobMarkers.updateTitle(File(root, "1"), "Real title")
        File(root, "2").mkdirs() // a folder with no marker is ignored
        File(root, "3").apply { mkdirs(); File(this, "job.json").writeText("{broken") }
        val lost = JobMarkers.leftOver(root)
        assertEquals(1, lost.size)
        assertEquals("Real title", lost[0].title)
        assertEquals("VIDEO", lost[0].kind)
        assertEquals(emptyList<JobMarkers.Lost>(), JobMarkers.leftOver(File(root, "missing")))
    }
}

class FolderTargetsTest {
    @Test fun samsungTriesMyFilesFirstOthersTheSystemFilesApp() {
        val s = FolderTargets.targets("Movies/SpeechKit404", samsung = true, sdk = 35)
        assertEquals(FolderTargets.MY_FILES, s[0].pkg)
        assertEquals("content://com.android.externalstorage.documents/document/primary%3AMovies%2FSpeechKit404", s[1].data)
        assertTrue(s.last().filesApp)
        val p = FolderTargets.targets("Movies/SpeechKit404", samsung = false, sdk = 35)
        assertEquals("vnd.android.document/directory", p[0].type)
        assertEquals(FolderTargets.MY_FILES, p[1].pkg)
        assertTrue(p.last().filesApp)
    }

    @Test fun oldAndroidHasNoFilesAppCategory() {
        val t = FolderTargets.targets("Android/data/com.uni404.speechkit/files/Movies/SpeechKit404", samsung = false, sdk = 28)
        assertTrue(t.none { it.filesApp })
        assertTrue(t[0].data!!.endsWith("primary%3AAndroid%2Fdata%2Fcom.uni404.speechkit%2Ffiles%2FMovies%2FSpeechKit404"))
    }

    /** The new entry points stay private to the app. */
    @Test fun cancelReceiverAndFolderActivityAreNotExported() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        for (name in listOf(".jobs.JobCancelReceiver", ".jobs.OpenFolderActivity")) {
            val block = manifest.substringAfter("android:name=\"$name\"").substringBefore("/>")
            assertTrue("$name must not be exported", block.contains("android:exported=\"false\""))
        }
    }
}
