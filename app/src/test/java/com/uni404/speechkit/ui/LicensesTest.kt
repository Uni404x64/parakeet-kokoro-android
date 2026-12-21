package com.uni404.speechkit.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LicensesTest {
    private fun file(path: String) = listOf(path, "../$path").map { File(it) }.first { it.exists() }

    /** The app's copy is the repo's THIRD_PARTY_NOTICES.md, word for word. */
    @Test fun assetMatchesRepoFile() {
        assertEquals(
            file("THIRD_PARTY_NOTICES.md").readText(),
            file("app/src/main/assets/$NOTICES_ASSET").readText(),
        )
    }

    /** Every Qualcomm library CI puts in the APK is named, with its hash, in the notices. */
    @Test fun everyQnnLibraryIsListed() {
        val script = file("scripts/build-sherpa-qnn.sh").readText()
        val libs = Regex("""libQnn\w*\.so""").findAll(script.substringAfter("for f in").substringBefore("; do")).map { it.value }.toList()
        assertTrue(libs.size >= 4)
        val notices = file("THIRD_PARTY_NOTICES.md").readText()
        libs.forEach { assertTrue("$it missing from notices", notices.contains("| `$it` | `")) }
        assertTrue(notices.contains("Additional permission under GNU GPL version 3 section 7"))
    }

    @Test fun readsMarkdownPlainly() {
        val l = noticeLines("# Title\n\n| A | **B** |\n|---|---|\n| `x` | [site](https://e.org) |\n```\nMIT text\n```\nEnd")
        assertEquals(NoticeLine.Heading("Title", 1), l[0])
        assertEquals(NoticeLine.Body("A · B"), l[2])
        assertEquals(NoticeLine.Body("x · site (https://e.org)"), l[3])
        assertEquals(NoticeLine.Verbatim("MIT text"), l[4])
        assertEquals(NoticeLine.Body("End"), l.last())
    }
}
