package com.uni404.speechkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(vm.saveFormat.mime)) { uri ->
        uri?.let { vm.saveAudio(it) }
    }
    val idle = vm.speakState == SpeakState.IDLE

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Text")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { pasteText(ctx)?.let { vm.updateSpeakText(it) } ?: run { vm.toast = "Clipboard is empty" } }) {
                    Icon(Icons.Filled.ContentPaste, null); Spacer(Modifier.width(6.dp)); Text("Paste")
                }
                TextButton(onClick = { vm.updateSpeakText("") }, enabled = vm.speakText.isNotEmpty()) { Text("Clear") }
            }
            OutlinedTextField(
                value = vm.speakText,
                onValueChange = { vm.updateSpeakText(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp),
                placeholder = { Text("Paste or type anything. Long text is fine, it starts talking after the first sentence.") },
            )
            Muted("${vm.speakText.length} characters")
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Voice")
                Spacer(Modifier.weight(1f))
                val v = Voices.byId(vm.voiceId)
                IconButton(onClick = { vm.sampleVoice(v) }) { Icon(Icons.Filled.VolumeUp, "Hear a sample") }
                OutlinedButton(onClick = { pickVoice = true }) {
                    Text("${v.label} · ${shortLang(v)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.ArrowDropDown, null)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speed", Modifier.weight(1f))
                Text("%.2fx".format(vm.speed))
            }
            Slider(
                value = vm.speed,
                onValueChange = { vm.setSpeedValue((it * 20).roundToInt() / 20f) },
                onValueChangeFinished = { vm.commitSpeed() },
                valueRange = 0.5f..2.0f,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (vm.speakState) {
                SpeakState.IDLE -> {
                    Button(onClick = { vm.speak() }, enabled = vm.speakText.isNotBlank(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Read it")
                    }
                    OutlinedButton(onClick = { vm.speak(fileOnly = true) }, enabled = vm.speakText.isNotBlank(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.AudioFile, null); Spacer(Modifier.width(8.dp)); Text("Make file only", maxLines = 1)
                    }
                }
                SpeakState.LOADING, SpeakState.GENERATING -> Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                    Text(if (vm.speakState == SpeakState.GENERATING) "Making file" else "Loading")
                }
                SpeakState.PLAYING, SpeakState.PAUSED -> {
                    Button(onClick = { vm.pauseOrResume() }, modifier = Modifier.weight(1f)) {
                        val paused = vm.speakState == SpeakState.PAUSED
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null)
                        Spacer(Modifier.width(8.dp)); Text(if (paused) "Resume" else "Pause")
                    }
                }
            }
            if (!idle) OutlinedButton(onClick = { vm.stopSpeak() }) { Icon(Icons.Filled.Stop, "Stop") }
        }
        if (vm.speakState == SpeakState.GENERATING) LinearProgressIndicator(progress = { vm.speakProgress }, modifier = Modifier.fillMaxWidth())
        if (vm.speakStatus.isNotEmpty()) Muted(vm.speakStatus)

        if (vm.lastWav != null && vm.speakState != SpeakState.GENERATING) {
            Panel {
                SectionTitle("Save the audio")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SaveFormat.entries.forEach { f ->
                        FilterChip(selected = vm.saveFormat == f, onClick = { vm.setSaveFormatValue(f) }, label = { Text(f.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { saveTo.launch(vm.suggestedFileName()) }, enabled = !vm.saving, modifier = Modifier.weight(1f)) {
                        if (vm.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Download, null)
                        Spacer(Modifier.width(8.dp)); Text(if (vm.saving) "Saving…" else "Save ${vm.saveFormat.label}")
                    }
                    OutlinedButton(onClick = { vm.shareWav()?.let { ctx.startActivity(android.content.Intent.createChooser(it, "Share audio")) } }) {
                        Icon(Icons.Filled.Share, "Share WAV")
                    }
                }
                Muted("You pick the folder. Audio you don't save is cleared out after a few new ones.")
            }
        }

        if (vm.unknownWords.isNotEmpty() || vm.guessedWords.isNotEmpty()) WordsPanel(vm) { fixWord = it }
    }

    if (pickVoice) VoiceDialog(vm, onDismiss = { pickVoice = false })
    fixWord?.let { w -> FixWordDialog(w, onDismiss = { fixWord = null }) { sl -> vm.addSoundsLike(w, sl); fixWord = null } }
}

private fun shortLang(v: Voice) = when (v.language) {
    "American English" -> "US"; "British English" -> "UK"; else -> v.language
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordsPanel(vm: AppViewModel, onFix: (String) -> Unit) {
    Panel {
        SectionTitle("Words Kokoro may get wrong")
        if (vm.unknownWords.isNotEmpty()) {
            Muted("Skipped (not in the dictionary). Tap one to tell Kokoro how to say it:")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.unknownWords.forEach { w -> AssistChip(onClick = { onFix(w) }, label = { Text(w) }) }
            }
        }
        if (vm.guessedWords.isNotEmpty()) {
            Muted("Read by splitting into smaller words. Tap to fix:")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.guessedWords.forEach { w -> AssistChip(onClick = { onFix(w) }, label = { Text(w) }) }
            }
        }
        Muted("All your fixes live in Settings, Pronunciations.")
    }
}

@Composable
private fun FixWordDialog(word: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var sl by remember(word) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How do you say \"$word\"?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("Type everyday words that sound like it, e.g. Uni = you knee, Termux = term mucks.")
                OutlinedTextField(value = sl, onValueChange = { sl = it }, singleLine = true, label = { Text("Sounds like") })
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
                val groups = Voices.BY_LANGUAGE.mapValues { (lang, list) ->
                    list.filter { q.isBlank() || it.name.contains(q, true) || lang.contains(q, true) }
                }.filterValues { it.isNotEmpty() }
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    groups.forEach { (lang, list) ->
                        item(key = "h-$lang") {
                            Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                                Text(lang, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                if (lang != "American English" && lang != "British English" && lang != "Chinese") {
                                    Muted("Reads English text with this accent. Native $lang text isn't supported in this build.")
                                }
                            }
                        }
                        items(list, key = { it.sid }) { v ->
                            val sel = v.sid == vm.voiceId
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.setVoice(v.sid); onDismiss() }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    v.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                )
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
