package com.uni404.speechkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.TranscriptState
import com.uni404.speechkit.engine.Segment

fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Transcript", text))
}

/** Whatever text is on the clipboard, or null when it's empty or not text. */
fun pasteText(ctx: Context): String? {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0)?.coerceToText(ctx)?.toString()?.takeIf { it.isNotEmpty() }
}

fun shareText(ctx: Context, text: String) {
    // A very long transcript can be too big for Android to pass to another app.
    runCatching {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
        }, "Share transcript"))
    }.onFailure {
        com.uni404.speechkit.CrashLog.error(ctx, "Share", it)
        android.widget.Toast.makeText(ctx, "Too long to share this way. Copy it instead.", android.widget.Toast.LENGTH_LONG).show()
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = LocalSpec.current.surface.c().copy(alpha = LocalSurfaceAlpha.current.cards)),
    ) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

/** The one line under a control (a switch, button or chips). Kept to 8 words; SettingsCopyTest checks. */
@Composable
fun Sub(text: String) = Muted(text)

@Composable
fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ProgressLine(st: TranscriptState) {
    if (st.running || st.phase.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (st.running) LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
            Muted(st.phase)
        }
    }
    st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
fun ViewModeChips(vm: AppViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Plain", "Paragraphs", "Timestamps").forEachIndexed { i, l ->
            FilterChip(selected = vm.transcriptView == i, onClick = { vm.setView(i) }, label = { Text(l) })
        }
    }
}

/**
 * Tab layout built for one-handed use: the content scrolls at the top, and the
 * things you press (inputs, main buttons) sit in a dock at the bottom.
 */
@Composable
fun DockedTab(
    scroll: androidx.compose.foundation.ScrollState,
    dock: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        Surface(color = LocalSpec.current.surface.c().copy(alpha = LocalSurfaceAlpha.current.bars), tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = dock)
        }
    }
}

/** Copy, Share and Read aloud for a transcript, kept in the bottom dock. */
@Composable
fun TranscriptActions(vm: AppViewModel, segments: List<Segment>) {
    val ctx = LocalContext.current
    val text = vm.textOf(segments)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { copyText(ctx, text); vm.toast = "Copied" }, enabled = text.isNotEmpty(), modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Copy")
        }
        OutlinedButton(onClick = { shareText(ctx, text) }, enabled = text.isNotEmpty()) { Icon(Icons.Filled.Share, "Share") }
        OutlinedButton(onClick = { vm.speakFromHistoryText(text) }, enabled = text.isNotEmpty()) { Icon(Icons.Filled.RecordVoiceOver, "Read aloud") }
    }
}

/** Transcript box. Its Copy button lives in the tab's bottom dock ([TranscriptActions]). */
@Composable
fun TranscriptBox(vm: AppViewModel, segments: List<Segment>, emptyHint: String) {
    val ctx = LocalContext.current
    val spec = LocalSpec.current
    val text = vm.textOf(segments)
    Panel {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            SectionTitle("Transcript")
            Spacer(Modifier.weight(1f))
            val words = remember(text) { if (text.isEmpty()) 0 else text.split(Regex("\\s+")).count { it.isNotEmpty() } }
            Muted(if (words == 0) "" else "$words words")
        }
        ViewModeChips(vm)
        // No inner scroll: the whole tab scrolls, so long transcripts never fight the page.
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .background(spec.background.c(), MaterialTheme.shapes.small)
                .padding(12.dp)
        ) {
            SelectionContainer {
                Text(
                    text.ifEmpty { emptyHint },
                    style = TextStyle(
                        // the app-wide text scale already applies to sp, so undo it here:
                        // the transcript has its own size slider
                        fontSize = (spec.transcriptFontSize / spec.fontScale).sp,
                        lineHeight = (spec.transcriptFontSize * 1.45f / spec.fontScale).sp,
                        fontFamily = if (spec.monoTranscript) FontFamily.Monospace else FontFamily.Default,
                        color = if (text.isEmpty()) spec.textMuted.c() else spec.transcriptText.c(),
                    )
                )
            }
        }
    }
}

/**
 * Material3 1.4.0 bug on near-full-height ModalBottomSheets: upward drag or fling left over
 * when an inner list hits its bottom leaks into the sheet's own nested-scroll handler and
 * can set the whole sheet oscillating with no finger down. Put this on the inner scrollable
 * (before verticalScroll / on the LazyColumn) to swallow only that upward leftover. Downward
 * leftover still reaches the sheet, so pulling down at the top of the list still closes it.
 */
object SheetEdgeGuard : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(
        consumed: androidx.compose.ui.geometry.Offset,
        available: androidx.compose.ui.geometry.Offset,
        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
    ): androidx.compose.ui.geometry.Offset =
        if (available.y < 0f) androidx.compose.ui.geometry.Offset(0f, available.y) else androidx.compose.ui.geometry.Offset.Zero

    override suspend fun onPostFling(
        consumed: androidx.compose.ui.unit.Velocity,
        available: androidx.compose.ui.unit.Velocity,
    ): androidx.compose.ui.unit.Velocity =
        if (available.y < 0f) androidx.compose.ui.unit.Velocity(0f, available.y) else androidx.compose.ui.unit.Velocity.Zero
}

/** Bottom room for a sheet's inner list once the sheet itself takes no insets: nav bar or keyboard, plus 24dp. */
@Composable
fun sheetBottomPadding(): androidx.compose.ui.unit.Dp =
    WindowInsets.navigationBars
        .union(WindowInsets.ime)
        .asPaddingValues().calculateBottomPadding() + 24.dp
