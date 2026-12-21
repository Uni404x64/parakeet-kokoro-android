package com.uni404.speechkit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class YtRuntimeTest {
    @Test fun progressLines() {
        assertEquals(42.3f, YtRuntime.percent("[download]  42.3% of   12.00MiB at  1.20MiB/s ETA 00:07"))
        assertEquals(100f, YtRuntime.percent("[download] 100% of 3.4MiB in 00:00:02"))
        assertNull(YtRuntime.percent("[youtube] abc: Downloading webpage"))
        assertNull(YtRuntime.percent("TITLE=100% real"))
    }

    @Test fun ytdlpVersionsCompareAsDates() {
        assertTrue(YtRuntime.newer("2026.12.20", "2026.12.12"))
        assertTrue(YtRuntime.newer("2027.01.02", "2026.12.31"))
        assertFalse(YtRuntime.newer("2026.12.12", "2026.12.12"))
        assertFalse(YtRuntime.newer("2026.12.12", "2026.12.12.1"))
        assertTrue(YtRuntime.newer("2026.12.12", ""))
        assertEquals("2026.12.12", YtRuntime.bundledYtdlpVersion("python=3.14.11\nyt-dlp=2026.12.12\n"))
    }

    @Test fun parentPidSurvivesOddNames() {
        assertEquals(1234, YtRuntime.parentFromStat("5678 (python) S 1234 5678 5678 0 -1"))
        assertEquals(42, YtRuntime.parentFromStat("99 (a) b (c)) R 42 99 99 0"))
    }

    @Test fun certificateBundleKeepsOnlyPem() {
        val f = "Certificate:\n  Data: ...\n-----BEGIN CERTIFICATE-----\nAAA\n-----END CERTIFICATE-----\nSHA1 Fingerprint=xx\n"
        assertEquals("-----BEGIN CERTIFICATE-----\nAAA\n-----END CERTIFICATE-----\n", YtRuntime.pemOnly(f))
    }

    /** The app no longer depends on youtubedl-android (GPL-3.0) in any form. */
    @Test fun noYoutubedlAndroid() {
        val gradle = listOf("build.gradle.kts", "app/build.gradle.kts").map { File(it) }.first { it.exists() && it.readText().contains("dependencies") }.readText()
        assertFalse(gradle.contains("youtubedl"))
        val src = listOf("src/main/java", "app/src/main/java").map { File(it) }.first { it.exists() }
        src.walk().filter { it.extension == "kt" }.forEach { assertFalse(it.path, it.readText().contains("com.yausername")) }
    }
}
