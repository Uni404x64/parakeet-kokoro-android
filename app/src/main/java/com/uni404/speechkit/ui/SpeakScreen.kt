package com.uni404.speechkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.SpeakState
import com.uni404.speechkit.audio.SaveFormat
import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.Voices
import kotlin.math.roundToInt

@Composable
fun SpeakScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    var pickVoice by remember { mutableStateOf(false) }
    var fixWord by remember { mutableStateOf<String?>(null) }
    var showSave by remember { mutableStateOf(false) }
    var showWords by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(vm.saveFormat.mime)) { uri ->
        uri?.let { vm.saveAudio(it) }
    }
    val saveSrt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        uri?.let { vm.saveSrt(it) }
    }
    LaunchedEffect(vm.saveRequest) { if (vm.saveRequest > 0) saveTo.launch(vm.suggestedFileName()) }
    LaunchedEffect(Unit) { vm.scanWords(0) }
    val idle = vm.speakState == SpeakState.IDLE

    // The text field keeps its own cursor; the view model keeps the text.
    var field by remember { mutableStateOf(TextFieldValue(vm.speakText, TextRange(vm.speakText.length))) }
    LaunchedEffect(vm.speakText) {
        if (field.text != vm.speakText) field = TextFieldValue(vm.speakText, TextRange(vm.speakText.length))
    }
    val flagged = remember(vm.unknownWords.toList(), vm.guessedWords.toList()) {
        (vm.unknownWords + vm.guessedWords).map { it.lowercase() }.toSet()
    }
    val underline = MaterialTheme.colorScheme.error
    val transform = remember(flagged, underline) { FlaggedWords(flagged, underline) }
    val wordAtCursor = remember(field.text, field.selection, flagged) {
        if (!field.selection.collapsed || flagged.isEmpty()) null
        else wordAt(field.text, field.selection.start)?.takeIf { it.lowercase() in flagged }
    }

    var speedOpen by remember { mutableStateOf(false) }
    // Top: voice, speed, extras. Middle: the shared text. Bottom: the two big buttons.
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val v = Voices.byId(vm.voiceId)
            AssistChip(
                onClick = { pickVoice = true },
                label = { Text("${v.label} · ${shortLang(v)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
                modifier = Modifier.weight(1f),
            )
            Box {
                AssistChip(onClick = { speedOpen = true }, label = { Text("%.2fx".format(vm.speed)) })
                DropdownMenu(expanded = speedOpen, onDismissRequest = { speedOpen = false; vm.commitSpeed() }) {
                    Column(Modifier.width(260.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text("Speed %.2fx".format(vm.speed), style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = vm.speed,
                            onValueChange = { vm.setSpeedValue((it * 20).roundToInt() / 20f) },
                            onValueChangeFinished = { vm.commitSpeed() },
                            valueRange = 0.5f..2.0f,
                        )
                        Row { listOf(0.8f, 1f, 1.2f, 1.5f).forEach { x ->
                            TextButton(onClick = { vm.setSpeedValue(x); vm.commitSpeed() }) { Text("${x}x") }
                        } }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Hear a sample") }, leadingIcon = { Icon(Icons.Filled.VolumeUp, null) },
                        onClick = { menu = false; vm.sampleVoice(v) })
                    DropdownMenuItem(text = { Text("Pronunciations") }, onClick = { menu = false; showWords = true })
                    DropdownMenuItem(
                        text = { Text("Save subtitles (.srt)") },
                        enabled = vm.wordsCurrent && vm.speakState == SpeakState.IDLE,
                        onClick = { menu = false; saveSrt.launch(vm.suggestedSrtName()) },
                    )
                }
            }
        }

        if (vm.speakState == SpeakState.GENERATING) LinearProgressIndicator(progress = { vm.speakProgress }, modifier = Modifier.fillMaxWidth())

        OutlinedTextField(
            value = field,
            onValueChange = { field = it; if (it.text != vm.speakText) vm.editStage(it.text) },
            modifier = Modifier.fillMaxWidth().weight(1f),
            visualTransformation = transform,
            placeholder = { Text("Paste or type text.") },
        )

        // Paste, Clear and Copy sit under the text, where a thumb reaches.
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { pasteText(ctx)?.let { vm.editStage(it) } ?: run { vm.toast = "Clipboard is empty" } }) {
                Icon(Icons.Filled.ContentPaste, "Paste")
            }
            IconButton(onClick = { vm.editStage("") }, enabled = vm.speakText.isNotEmpty()) { Icon(Icons.Filled.Clear, "Clear") }
            IconButton(onClick = { copyText(ctx, vm.speakText); vm.toast = "Copied" }, enabled = vm.speakText.isNotEmpty()) {
                Icon(Icons.Filled.ContentCopy, "Copy")
            }
            Spacer(Modifier.weight(1f))
            if (flagged.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                    Text("${flagged.size} to check", style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
                Spacer(Modifier.width(8.dp))
            }
            Muted("${vm.speakText.length} chars")
        }
        if (wordAtCursor != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kokoro may misread \"$wordAtCursor\"", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { fixWord = wordAtCursor }) { Text("Fix how it sounds") }
        }
        if (vm.speakStatus.isNotEmpty() && vm.speakStatus.contains("error", ignoreCase = true)) {
            Text(vm.speakStatus, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        if (vm.wordsCurrent) WordReader(vm)

        // The finished audio, until closed or the next run replaces it.
        var stripClosed by remember(vm.lastWav) { mutableStateOf(false) }
        if (vm.lastWav != null && idle && !stripClosed) Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = MaterialTheme.shapes.medium,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { AudioSeekBar(vm) }
                IconButton(onClick = { vm.pauseWav(); stripClosed = true }) { Icon(Icons.Filled.Close, "Hide the player") }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (vm.speakState) {
                SpeakState.IDLE -> {
                    Button(onClick = { vm.speak() }, enabled = vm.speakText.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Read it")
                    }
                    OutlinedButton(onClick = { showSave = true }, enabled = vm.speakText.isNotBlank() && !vm.saving, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        if (vm.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Download, null)
                        Spacer(Modifier.width(8.dp)); Text(if (vm.saving) "Saving…" else "Save file", maxLines = 1)
                    }
                }
                SpeakState.LOADING, SpeakState.GENERATING -> Button(onClick = { vm.stopSpeak() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(8.dp))
                    Text("Stop")
                }
                SpeakState.PLAYING, SpeakState.PAUSED -> {
                    Button(onClick = { vm.stopSpeak() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop")
                    }
                    OutlinedButton(onClick = { vm.pauseOrResume() }, modifier = Modifier.heightIn(min = 52.dp)) {
                        val paused = vm.speakState == SpeakState.PAUSED
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (paused) "Resume" else "Pause")
                    }
                }
            }
        }
    }

    if (pickVoice) VoiceDialog(vm, onDismiss = { pickVoice = false })
    if (showSave) SaveDialog(vm, onDismiss = { showSave = false }) { f -> showSave = false; vm.saveAs(f) }
    if (showWords) PronunciationsSheet(vm, onDismiss = { showWords = false })
    fixWord?.let { w ->
        FixWordDialog(w, onHear = { vm.previewSaying(it) }, onDismiss = { fixWord = null }) { sl -> vm.addSoundsLike(w, sl); fixWord = null }
    }
}

/**
 * The words being read, one line at a time, the spoken word lit. Tap a word to play the
 * finished audio from there. Timings come from Kokoro's own phoneme durations.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WordReader(vm: AppViewModel) {
    var pos by remember { mutableStateOf(0) }
    LaunchedEffect(vm.speakState, vm.wavPlaying) {
        while (true) { pos = vm.readerPositionMs(); kotlinx.coroutines.delay(80) }
    }
    val words = vm.timedWords
    val at = words.indexOfLast { it.startMs <= pos }.coerceAtLeast(0)
    val line = words.getOrNull(at)?.sentence ?: 0
    val shown = words.withIndex().filter { it.value.sentence == line }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = MaterialTheme.shapes.medium) {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            shown.forEach { (i, w) ->
                val lit = i == at && pos < w.endMs + 250
                Text(
                    w.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (lit) FontWeight.Bold else FontWeight.Normal,
                    color = if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clickable { vm.playFromWord(w) }.padding(vertical = 2.dp),
                )
            }
        }
    }
}

/** Play the finished audio from any point: drag the bar to jump around. */
@Composable
private fun AudioSeekBar(vm: AppViewModel) {
    LaunchedEffect(vm.lastWav) { vm.loadWavInfo() }
    var dragging by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.toggleWavPlay() }) {
            Icon(if (vm.wavPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (vm.wavPlaying) "Pause" else "Play")
        }
        Text(clockMs(vm.wavPosMs), style = MaterialTheme.typography.labelSmall)
        Slider(
            value = vm.wavPosMs.toFloat().coerceIn(0f, vm.wavDurMs.coerceAtLeast(1).toFloat()),
            onValueChange = { dragging = true; vm.scrubWav(it.toInt()) },
            onValueChangeFinished = { dragging = false; vm.seekWav(vm.wavPosMs) },
            valueRange = 0f..vm.wavDurMs.coerceAtLeast(1).toFloat(),
            enabled = vm.wavDurMs > 0,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
        )
        Text(clockMs(vm.wavDurMs), style = MaterialTheme.typography.labelSmall)
    }
}

private fun clockMs(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** One Save button: pick the format here, then the folder. */
@Composable
private fun SaveDialog(vm: AppViewModel, onDismiss: () -> Unit, onPick: (SaveFormat) -> Unit) {
    val ctx = LocalContext.current
    val ready = vm.audioIsCurrent
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SaveFormat.entries.forEach { f ->
                    OutlinedButton(onClick = { onPick(f) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(f.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                when (f) {
                                    SaveFormat.MP3 -> "Plays anywhere"
                                    SaveFormat.M4A -> "Smaller"
                                    SaveFormat.WAV -> "Full quality"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        dismissButton = {
            if (ready) TextButton(onClick = {
                onDismiss(); vm.shareWav()?.let { ctx.startActivity(android.content.Intent.createChooser(it, "Share audio")) }
            }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text("Share WAV") }
        },
    )
}

/** Underlines words Kokoro may get wrong, like a spell checker. */
private class FlaggedWords(val words: Set<String>, val color: androidx.compose.ui.graphics.Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (words.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val b = AnnotatedString.Builder(text)
        WORD.findAll(text.text).forEach { m ->
            if (m.value.lowercase() in words) {
                b.addStyle(SpanStyle(textDecoration = TextDecoration.Underline, color = color), m.range.first, m.range.last + 1)
            }
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
    override fun equals(other: Any?) = other is FlaggedWords && other.words == words && other.color == color
    override fun hashCode() = words.hashCode()
}

private val WORD = Regex("[\\p{L}][\\p{L}\\p{M}'’-]*")

/** The word around [pos] in [text], or null. */
private fun wordAt(text: String, pos: Int): String? =
    WORD.findAll(text).firstOrNull { pos >= it.range.first && pos <= it.range.last + 1 }?.value

/** The saved pronunciations, opened from the Speak tab's ⋮ menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PronunciationsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadCustomLexicon() }
    var text by remember(vm.customLexicon) { mutableStateOf(vm.customLexicon) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Pronunciations")
            Muted("One per line: word = sounds like\n  Uni = you knee\n  Uni || j ˈ u n i   (exact phonemes)")
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveCustomLexicon(text); onDismiss() }, enabled = text != vm.customLexicon, modifier = Modifier.weight(1f)) { Text("Save") }
                OutlinedButton(onClick = { text = vm.customLexicon }, enabled = text != vm.customLexicon) { Text("Undo changes") }
            }
        }
    }
}

private fun shortLang(v: Voice) = when (v.language) {
    "American English" -> "US"; "British English" -> "UK"; else -> v.language
}

@Composable
private fun FixWordDialog(word: String, onHear: (String) -> Unit, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var sl by remember(word) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How do you say \"$word\"?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("Type how it sounds, like you knee.")
                OutlinedTextField(
                    value = sl, onValueChange = { sl = it }, singleLine = true, label = { Text("Sounds like") },
                    trailingIcon = { IconButton(onClick = { onHear(sl) }, enabled = sl.isNotBlank()) { Icon(Icons.Filled.VolumeUp, "Hear it") } },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(sl) }, enabled = sl.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Search box plus every voice grouped by language, each with its own sample button. */
@Composable
private fun VoiceDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pick a voice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    placeholder = { Text("Search name or language") }, modifier = Modifier.fillMaxWidth(),
                )
                val all = (if (vm.customVoices.isNotEmpty()) mapOf("My voices" to vm.customVoices.toList()) else emptyMap()) + Voices.BY_LANGUAGE
                val groups = all.mapValues { (lang, list) ->
                    list.filter { q.isBlank() || it.name.contains(q, true) || lang.contains(q, true) }
                }.filterValues { it.isNotEmpty() }
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    groups.forEach { (lang, list) ->
                        item(key = "h-$lang") {
                            Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                                Text(lang, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                if (lang != "American English" && lang != "British English" && lang != "Chinese" && lang != "My voices") {
                                    Muted("Reads English with this accent.")
                                }
                                if (lang == "American English") Muted("Grades are hexgrad's: how much good audio each voice had.")
                            }
                        }
                        items(list, key = { it.id }) { v ->
                            val sel = v.id == vm.voiceId
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.setVoice(v.id); onDismiss() }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    v.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                v.grade?.let { g ->
                                    val best = g.startsWith("A") || g.startsWith("B")
                                    Text(
                                        g, style = MaterialTheme.typography.labelMedium,
                                        color = if (best) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (best) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                                IconButton(onClick = { vm.sampleVoice(v) }) { Icon(Icons.Filled.VolumeUp, "Sample ${v.name}") }
                            }
                        }
                        item(key = "d-$lang") { HorizontalDivider() }
                    }
                }
                Row { Spacer(Modifier.weight(1f)); TextButton(onClick = onDismiss) { Text("Close") } }
            }
        }
    }
}
