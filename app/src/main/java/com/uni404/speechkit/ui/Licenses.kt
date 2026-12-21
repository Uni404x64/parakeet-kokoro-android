package com.uni404.speechkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** The notices file shipped in assets, the same text as THIRD_PARTY_NOTICES.md in the repo. */
internal const val NOTICES_ASSET = "THIRD_PARTY_NOTICES.md"

/** One line of the notices as the viewer shows it. */
internal sealed interface NoticeLine {
    data class Heading(val text: String, val level: Int) : NoticeLine
    data class Body(val text: String) : NoticeLine
    /** Inside a ``` block: license text, shown as written. */
    data class Verbatim(val text: String) : NoticeLine
    data object Gap : NoticeLine
}

/**
 * Plain reading of the Markdown, no library: headings, table rows as "a · b · c", license
 * blocks as written, and the light markup (**, `, links) taken out.
 */
internal fun noticeLines(md: String): List<NoticeLine> {
    val out = mutableListOf<NoticeLine>()
    var fenced = false
    for (raw in md.lines()) {
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) { fenced = !fenced; if (!fenced) out += NoticeLine.Gap; continue }
        if (fenced) { out += NoticeLine.Verbatim(line); continue }
        when {
            line.isBlank() -> if (out.lastOrNull() !is NoticeLine.Gap) out += NoticeLine.Gap
            line.startsWith("#") -> {
                val level = line.takeWhile { it == '#' }.length
                out += NoticeLine.Heading(plain(line.drop(level).trim()), level)
            }
            line.startsWith("|") -> {
                val cells = line.trim().trim('|').split("|").map { plain(it.trim()) }
                if (cells.all { c -> c.isEmpty() || c.all { it == '-' || it == ':' } }) continue // |---| rows
                val shown = cells.filter { it.isNotEmpty() }
                if (shown.isNotEmpty()) out += NoticeLine.Body(shown.joinToString(" · "))
            }
            else -> out += NoticeLine.Body(plain(line))
        }
    }
    return out
}

/** Drops Markdown emphasis and code marks, and turns [text](url) into "text (url)". */
internal fun plain(s: String): String =
    s.replace(Regex("""\[([^\]]+)]\(([^)]+)\)""")) { m ->
        val url = m.groupValues[2]
        if (url.startsWith("http")) "${m.groupValues[1]} ($url)" else m.groupValues[1]
    }.replace("**", "").replace("`", "")

/** Settings → About → Licenses & notices: the full notices, full screen; Back closes it. */
@Composable
fun LicensesDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lines = remember {
        runCatching { ctx.assets.open(NOTICES_ASSET).bufferedReader().use { it.readText() } }
            .map { noticeLines(it) }
            .getOrElse { listOf(NoticeLine.Body("Couldn't read the notices file. They're in THIRD_PARTY_NOTICES.md on GitHub.")) }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close") }
                Text("Licenses & notices", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            SelectionContainer {
                LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    itemsIndexed(lines) { _, l ->
                        when (l) {
                            is NoticeLine.Heading -> Text(
                                l.text, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                                style = if (l.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                            )
                            is NoticeLine.Body -> Text(l.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            is NoticeLine.Verbatim -> Text(
                                l.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            NoticeLine.Gap -> Text("", fontSize = 6.sp)
                        }
                    }
                }
            }
        }
    }
}
