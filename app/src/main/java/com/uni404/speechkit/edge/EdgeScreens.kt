package com.uni404.speechkit.edge

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.data.HistoryItem

private val EdgeColors = darkColorScheme(primary = Color(0xFF8AB4F8))

@Composable
private fun EdgeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = EdgeColors, content = content)

/** The floating pill next to the tab while dictating, and the note's Copy | Continue | × after. */
@Composable
fun EdgePill(
    ui: EdgeUiState,
    onStop: () -> Unit,
    onFlip: () -> Unit,
    onCopy: () -> Unit,
    onContinue: () -> Unit,
    onClose: () -> Unit,
) = EdgeTheme {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 6.dp, shadowElevation = 8.dp,
        modifier = Modifier.widthIn(min = 180.dp, max = 300.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ui.dest?.let { d ->
                    // Field ↔ Note: tap to flip where the words go.
                    AssistChip(
                        onClick = onFlip, enabled = ui.listening,
                        label = { Text(if (d == EdgeRoute.Dest.FIELD) "Field" else "Note", maxLines = 1) },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    ui.status ?: "", style = MaterialTheme.typography.labelMedium,
                    color = if (ui.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (ui.listening) IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, "Stop") }
                else IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
            }
            if (ui.listening) LinearProgressIndicator(progress = { ui.level }, modifier = Modifier.fillMaxWidth())
            if (ui.shown.isNotBlank()) Text(ui.shown, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (ui.draft.isNotBlank()) Text(
                ui.draft, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!ui.listening && ui.endNote != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCopy) { Text("Copy") }
                TextButton(onClick = onContinue) { Text("Continue") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("×") }
            }
        }
    }
}

/** The transcript shelf: History's transcripts, pinned first, to copy or put in the text box. */
@Composable
fun EdgeDrawer(
    ui: EdgeUiState,
    right: Boolean,
    onClose: () -> Unit,
    onMic: () -> Unit,
    onSearch: () -> Unit,
    onClipboard: () -> Unit,
    onCopy: (HistoryItem) -> Unit,
    onInsert: (HistoryItem) -> Unit,
    onPin: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
    onContinue: () -> Unit,
) = EdgeTheme {
    val shape = if (right) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp, shadowElevation = 12.dp, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Transcripts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onMic) {
                    Icon(if (ui.listening && ui.inDrawer) Icons.Filled.Stop else Icons.Filled.Mic, if (ui.listening) "Stop" else "Dictate a note",
                        tint = if (ui.listening) Color(0xFFFF5252) else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = onClipboard) { Icon(Icons.Filled.ContentPaste, "Add the clipboard") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
            }
            if (ui.inDrawer && (ui.listening || ui.status != null)) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ui.status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (ui.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (ui.listening) LinearProgressIndicator(progress = { ui.level }, modifier = Modifier.fillMaxWidth())
                    if (ui.shown.isNotBlank()) Text(ui.shown, style = MaterialTheme.typography.bodyMedium)
                    if (ui.draft.isNotBlank()) Text(ui.draft, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                    if (!ui.listening && ui.endNote != null) TextButton(onClick = onContinue) { Text("Continue this note") }
                }
            }
            if (ui.searching) {
                val fr = remember { FocusRequester() }
                OutlinedTextField(
                    value = ui.query, onValueChange = { ui.query = it }, singleLine = true,
                    placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                    modifier = Modifier.fillMaxWidth().focusRequester(fr),
                )
                LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
            } else Surface(
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onSearch),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(ui.query.ifEmpty { "Search" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ui.shelfNote?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val q = ui.query.trim()
            val shown = ui.items
                .filter { q.isEmpty() || it.text.contains(q, ignoreCase = true) || it.title.contains(q, ignoreCase = true) }
                .sortedByDescending { it.pinned } // stable: newest first within each group
            if (shown.isEmpty()) Text(
                if (ui.items.isEmpty()) "Nothing here yet. Dictated notes and transcripts show up here." else "No match.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp),
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(shown, key = { it.id }) { item ->
                    ShelfCard(ui, item, onCopy, onInsert, onPin, onDelete)
                }
            }
        }
    }
}

@Composable
private fun ShelfCard(
    ui: EdgeUiState,
    item: HistoryItem,
    onCopy: (HistoryItem) -> Unit,
    onInsert: (HistoryItem) -> Unit,
    onPin: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
) {
    val open = ui.expanded == item.id
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (item.pinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().clickable { ui.expanded = if (open) null else item.id; ui.deleteAsk = null },
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.pinned) Icon(Icons.Filled.PushPin, "Pinned", Modifier.size(14.dp))
                Text(
                    DateUtils.getRelativeTimeSpanString(item.time).toString() + " · ${item.words} words",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = if (item.pinned) 4.dp else 0.dp),
                )
                IconButton(onClick = { onCopy(item) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.ContentCopy, "Copy", Modifier.size(18.dp)) }
            }
            if (open) {
                Box(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(item.text, style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onCopy(item) }) { Text("Copy") }
                    TextButton(onClick = { onInsert(item) }, enabled = ui.canInsert) { Text("Insert") }
                    IconButton(onClick = { onPin(item) }) {
                        Icon(if (item.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, if (item.pinned) "Unpin" else "Pin")
                    }
                    Spacer(Modifier.weight(1f))
                    if (ui.deleteAsk == item.id) TextButton(onClick = { onDelete(item) }) { Text("Delete?", color = MaterialTheme.colorScheme.error) }
                    else IconButton(onClick = { ui.deleteAsk = item.id }) { Icon(Icons.Filled.Delete, "Delete") }
                }
                if (!ui.canInsert) Text(
                    "Insert needs a text box focused before you open the drawer.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
