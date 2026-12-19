package com.uni404.speechkit.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.data.HistoryItem
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistorySheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val items = remember(vm.historyItems, query) {
        vm.historyItems.filter { query.isBlank() || it.title.contains(query, true) || it.text.contains(query, true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // M3 1.4.0 oscillation bug: the sheet takes no insets; the list pads itself instead.
        contentWindowInsets = { WindowInsets(0.dp) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 12.dp)) {
            // Same chip bar as Settings: transcripts, or saved videos and audio.
            var tab by rememberSaveable { mutableStateOf(0) }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Transcripts", "Media").forEachIndexed { i, label ->
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }, modifier = Modifier.weight(1f))
                }
            }
            if (tab == 1) {
                MediaView(vm, onDismiss)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.weight(1f), placeholder = { Text("Search history") },
                )
                TextButton(onClick = { confirmClear = true }, enabled = vm.historyItems.isNotEmpty()) { Text("Clear all") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted("${vm.historyItems.size} saved, only on this phone")
                Spacer(Modifier.weight(1f))
                Text("Save new", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = vm.saveHistoryOn, onCheckedChange = { vm.setSaveHistory(it) })
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().nestedScroll(SheetEdgeGuard),
                contentPadding = PaddingValues(top = 8.dp, bottom = sheetBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                // No stretch at the ends to fight the sheet's own drag (build 37 bug 2).
                overscrollEffect = null,
            ) {
                if (items.isEmpty()) item(key = "empty") {
                    Muted(if (query.isBlank()) "Nothing yet. Transcripts and dictation land here." else "No matches.")
                }
                items(items, key = { it.id }) { HistoryRow(vm, it) }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear all history?") },
        text = { Text("This deletes every saved transcript on this phone except pinned ones. It can't be undone.") },
        confirmButton = { TextButton(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Delete all") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
private fun HistoryRow(vm: AppViewModel, item: HistoryItem) {
    val ctx = LocalContext.current
    val spec = LocalSpec.current
    var open by remember(item.id) { mutableStateOf(false) }
    // Tap loads the entry into the shared text; the arrow shows it in full here.
    Panel(Modifier.clickable { vm.loadHistoryText(item.text) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Muted("${kindLabel(item.kind)} · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.time))} · ${item.words} words")
            }
        }
        if (open) {
            SelectionContainer {
                Text(
                    item.text,
                    color = spec.transcriptText.c(),
                    fontSize = (spec.transcriptFontSize / spec.fontScale).sp,
                    fontFamily = if (spec.monoTranscript) FontFamily.Monospace else FontFamily.Default,
                )
            }
        } else {
            Text(item.text, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row {
            IconButton(onClick = { copyText(ctx, item.text); vm.toast = "Copied" }) { Icon(Icons.Filled.ContentCopy, "Copy") }
            IconButton(onClick = { shareText(ctx, item.text) }) { Icon(Icons.Filled.Share, "Share") }
            IconButton(onClick = { vm.speakFromHistory(item) }) { Icon(Icons.Filled.RecordVoiceOver, "Read aloud") }
            IconButton(onClick = { open = !open }) { Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Show less" else "Show all") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.deleteHistory(item) }) { Icon(Icons.Filled.Delete, "Delete") }
        }
    }
}

private fun kindLabel(k: String) = when (k) {
    "youtube" -> "YouTube"; "file" -> "File"; "live" -> "Live"; "speak" -> "Speak"; else -> k
}
