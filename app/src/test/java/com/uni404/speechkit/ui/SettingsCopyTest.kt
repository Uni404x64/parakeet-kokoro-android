package com.uni404.speechkit.ui

import com.uni404.speechkit.jobs.ShareActions
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps Settings short (Uni's copy rules): the one line under a control, [Sub], is 8 words at
 * most, and any other Settings line, [Muted], 10 at most. A "${...}" counts as one word.
 */
class SettingsCopyTest {
    private fun source(path: String) = listOf("src/main/java/com/uni404/speechkit/$path", "app/src/main/java/com/uni404/speechkit/$path")
        .map { File(it) }.first { it.exists() }.readText()

    private val files = listOf("ui/SettingsScreen.kt", "edge/EdgeDrawerSettings.kt", "ui/VoiceLab.kt").associateWith { source(it) }

    private fun words(s: String): Int =
        s.replace(Regex("""\$\{[^}]*}"""), "X").replace("\\n", " ").split(Regex("\\s+")).count { it.isNotBlank() }

    /** The string literals inside every `name(...)` call in [src]. */
    private fun literals(src: String, name: String): List<String> {
        val out = ArrayList<String>()
        var i = src.indexOf("$name(")
        while (i >= 0) {
            var j = i + name.length + 1
            var depth = 1
            val call = StringBuilder()
            var inStr = false
            while (j < src.length && depth > 0) {
                val c = src[j]
                if (inStr) {
                    if (c == '\\') { call.append(c).append(src[j + 1]); j += 2; continue }
                    if (c == '"') inStr = false
                } else {
                    if (c == '"') inStr = true
                    if (c == '(') depth++
                    if (c == ')') depth--
                }
                call.append(c); j++
            }
            Regex(""""((?:[^"\\]|\\.)*)"""").findAll(call).forEach { out += it.groupValues[1] }
            i = src.indexOf("$name(", j)
        }
        return out
    }

    @Test fun controlLinesAreEightWordsAtMost() {
        val long = files.flatMap { (f, src) -> literals(src, "Sub").filter { words(it) > 8 }.map { "$f: $it" } } +
            ShareActions.Action.entries.map { it.description }.filter { words(it) > 8 } +
            SettingsGroup.entries.map { it.sub }.filter { words(it) > 8 }
        assertTrue("Over 8 words: $long", long.isEmpty())
    }

    @Test fun otherSettingsLinesAreTenWordsAtMost() {
        val long = files.flatMap { (f, src) -> literals(src, "Muted").filter { words(it) > 10 }.map { "$f: $it" } }
        assertTrue("Over 10 words: $long", long.isEmpty())
    }
}
