package com.uni404.speechkit.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.SpeakState
import com.uni404.speechkit.engine.Voices

@Composable
fun SpeakScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Text")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { vm.updateSpeakText(it) }
                }) { Icon(Icons.Filled.ContentPaste, null); Spacer(Modifier.width(6.dp)); Text("Paste") }
                TextButton(onClick = { vm.updateSpeakText("") }) { Text("Clear") }
            }
            OutlinedTextField(
                value = vm.speakText,
                onValueChange = { vm.updateSpeakText(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp),
                placeholder = { Text("Paste or type anything. Long text is fine, it starts talking after the first sentence.") },
            )
            Muted("${vm.speakText.length} characters")
        }

        VoicePicker(vm)

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Speed")
                Spacer(Modifier.weight(1f))
                Text("%.2fx".format(vm.speed))
            }
            Slider(value = vm.speed, onValueChange = { vm.setSpeedValue((it * 20).toInt() / 20f) }, valueRange = 0.5f..2.0f)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (vm.speakState) {
                SpeakState.IDLE -> Button(onClick = { vm.speak() }, enabled = vm.speakText.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Read it")
                }
                SpeakState.LOADING -> Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                    CircularProgressIndicator(Modifier.width(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Loading")
                }
                SpeakState.PLAYING, SpeakState.PAUSED -> {
                    Button(onClick = { vm.pauseOrResume() }, modifier = Modifier.weight(1f)) {
                        val paused = vm.speakState == SpeakState.PAUSED
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null)
                        Spacer(Modifier.width(8.dp)); Text(if (paused) "Resume" else "Pause")
                    }
                }
            }
            if (vm.speakState != SpeakState.IDLE) OutlinedButton(onClick = { vm.stopSpeak() }) { Icon(Icons.Filled.Stop, null) }
        }
        if (vm.speakStatus.isNotEmpty()) Muted(vm.speakStatus)

        if (vm.lastWav != null && vm.speakState == SpeakState.IDLE) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.shareWav()?.let { ctx.startActivity(android.content.Intent.createChooser(it, "Share audio")) } }) {
                    Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text("Share audio")
                }
                OutlinedButton(onClick = { vm.saveWavToMusic() }) {
                    Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text("Save WAV")
                }
            }
        }
    }
}

@Composable
private fun VoicePicker(vm: AppViewModel) {
    val current = Voices.byId(vm.voiceId)
    var lang by remember { mutableStateOf(current.language) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Voice")
            Spacer(Modifier.weight(1f))
            Text(current.label, color = MaterialTheme.colorScheme.primary)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Voices.BY_LANGUAGE.keys.toList()) { l ->
                FilterChip(selected = l == lang, onClick = { lang = l }, label = { Text(l) })
            }
        }
        val voices = Voices.BY_LANGUAGE[lang].orEmpty()
        voices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { v ->
                    FilterChip(
                        selected = v.sid == vm.voiceId,
                        onClick = { vm.setVoice(v.sid) },
                        label = { Text(v.label, maxLines = 1) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (lang != "American English" && lang != "British English") {
            Muted("This build ships English and Chinese pronunciation dictionaries, so other-language voices work best reading English text.")
        }
    }
}
